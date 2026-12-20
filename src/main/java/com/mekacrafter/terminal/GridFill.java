package com.mekacrafter.terminal;

import com.mekacrafter.common.content.tile.MekaCrafterBlockEntity;
import com.mekacrafter.crafting.recipe.RecipePlanner;
import com.mekacrafter.model.*;
import java.util.*;
import mekanism.api.AutomationType;
import mekanism.common.content.qio.*;
import mekanism.common.inventory.container.QIOItemViewerContainer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import static com.mekacrafter.terminal.Terminal.*;

@EventBusSubscriber(modid="mekacrafter")
public final class GridFill {
    private record Pending(QIOItemViewerContainer menu, int grid, QIOFrequency frequency,
                           List<ItemStack> before, String recipe, Set<ItemIdentity> ordered, long expires) {}
    private static final Map<UUID, Pending> waiting = new HashMap<>();
    private static final String SAVE = "mekacrafter:pending";
    static void clear() { waiting.clear(); }

    private static List<ItemStack> contents(QIOCraftingWindow window) {
        List<ItemStack> stacks = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            var slot = window.getInputSlot(i);
            stacks.add(slot.resource().toStack(slot.amountAsInt()));
        }
        return stacks;
    }

    @SubscribeEvent
    public static void retry(ServerTickEvent.Post event) {
        if (waiting.isEmpty() || event.getServer().getTickCount()%10 != 0) return;
        waiting.entrySet().removeIf(entry -> {
            var p = event.getServer().getPlayerList().getPlayer(entry.getKey());
            Pending job = entry.getValue();
            if (p == null || p.containerMenu != job.menu || frequency(p) != job.frequency ||
                p.level().getGameTime() > job.expires || job.menu.getSelectedCraftingGrid(p.getUUID()) != job.grid) return true;
            var window = job.menu.getCraftingWindow(job.grid);
            var current = contents(window);
            for (int i=0;i<9;i++) if (!ItemStack.matches(current.get(i),job.before.get(i))) return true;
            var holder = recipe(p,job.recipe);
            if (holder == null || !(holder.value() instanceof CraftingRecipe craft)) return true;
            var missing = fill(p,job.menu,job.frequency,window,craft);
            if (missing == null) return true;
            if (!missing.isEmpty()) {
                var target=FrequencyTarget.of(job.frequency);
                if (job.ordered.stream().anyMatch(item -> Terminal.hasOrder(target,item))) return false;
                p.sendSystemMessage(tr("notready"),true);
                return true;
            }
            p.getPersistentData().remove(SAVE);
            p.sendSystemMessage(tr("filled"),true);
            return true;
        });
    }

    static void start(ServerPlayer p, QIOItemViewerContainer menu, QIOFrequency f, MekaCrafterBlockEntity tile, Request r) {
        int index = menu.getSelectedCraftingGrid(p.getUUID());
        if (index < 0 || index >= IQIOCraftingWindowHolder.MAX_CRAFTING_WINDOWS) { message(p,r,tr("grid")); return; }
        boolean resume = r.op()==Op.RESUME;
        var data = p.getPersistentData().getCompoundOrEmpty(SAVE);
        if (resume && (!data.contains("frequency") ||
            !FrequencyTarget.of(f).equals(FrequencyTarget.load(data.getCompoundOrEmpty("frequency"))))) {
            message(p,r,tr("nothing")); return;
        }
        String id = resume ? data.getStringOr("recipe","") : r.recipe();
        var holder = recipe(p,id);
        if (holder == null || !(holder.value() instanceof CraftingRecipe craft)) { message(p,r,tr("invalid")); return; }
        var window = menu.getCraftingWindow(index);
        var missing = fill(p,menu,f,window,craft);
        if (missing == null) { message(p,r,tr("conflict")); return; }
        if (missing.isEmpty()) {
            waiting.remove(p.getUUID());
            p.getPersistentData().remove(SAVE);
            message(p,r,tr("filled")); return;
        }
        if (resume) { message(p,r,tr("notready")); return; }
        if (tile == null) { message(p,r,tr("offline")); return; }
        var planner = new RecipePlanner(p.level(),200000,0);
        Map<ItemIdentity,Integer> orders = new LinkedHashMap<>();
        for (Ingredient ingredient : missing) {
            ItemIdentity chosen=null;
            for (var item : ingredient.items().toList()) {
                var stack=new ItemStack(item);
                if (!ingredient.test(stack)) continue;
                var candidate=ItemIdentity.of(stack);
                int rank=planner.supplyRank(candidate,f);
                if (rank==2) { chosen=candidate; break; }
                if (rank==1 && chosen==null) chosen=candidate;
            }
            if (chosen==null) { message(p,r,tr("raw")); return; }
            orders.merge(chosen,1,Integer::sum);
        }
        if (tile.getJobs().stream().filter(j -> !j.state().isTerminal()).count()+orders.size()>24) {
            message(p,r,net.minecraft.network.chat.Component.translatable("mekacrafter.message.queue_full")); return;
        }
        var previous = waiting.get(p.getUUID());
        if (previous != null && previous.recipe.equals(id) && previous.frequency == f) {
            message(p,r,tr("notready")); return;
        }
        for (var order : orders.entrySet()) tile.enqueue(p,order.getKey().toStack(1),order.getValue(),"");
        data.putString("recipe",id);
        data.put("frequency",FrequencyTarget.of(f).save());
        p.getPersistentData().put(SAVE,data);
        waiting.put(p.getUUID(),new Pending(menu,index,f,contents(window),id,Set.copyOf(orders.keySet()),p.level().getGameTime()+12000));
        message(p,r,tr("pending"));
    }

    // The grid and inventory are never reserved while a machine is running.
    // A partial attempt rolls back both the player slots and the QIO drive.
    public static List<Ingredient> fill(ServerPlayer p, QIOItemViewerContainer menu, QIOFrequency f,
                                 QIOCraftingWindow window, CraftingRecipe craft) {
        Ingredient[] layout = new Ingredient[9];
        if (craft instanceof ShapedRecipe shaped) {
            if (shaped.getWidth()>3 || shaped.getHeight()>3) return null;
            var slots = shaped.getIngredients();
            for (int i=0;i<slots.size();i++) layout[i/shaped.getWidth()*3+i%shaped.getWidth()] = slots.get(i).orElse(null);
        } else {
            var left = new ArrayList<>(craft.placementInfo().ingredients());
            if (left.size()>9 || left.isEmpty()) return null;
            for (int i=0;i<9;i++) {
                var slot = window.getInputSlot(i);
                if (!slot.isEmpty()) {
                    var match = left.stream().filter(k -> k.test(slot.resource().toStack())).findFirst();
                    if (match.isEmpty()) return null;
                    layout[i] = match.get();
                    left.remove(layout[i]);
                }
            }
            for (int i=0;i<9 && !left.isEmpty();i++) if (layout[i]==null) layout[i]=left.removeFirst();
        }
        List<Ingredient> missing = new ArrayList<>();
        try (Transaction tx = Transaction.openRoot()) {
            for (int i=0;i<9;i++) {
                var slot = window.getInputSlot(i);
                Ingredient need = layout[i];
                if (!slot.isEmpty()) {
                    if (need==null || !need.test(slot.resource().toStack())) return null;
                    continue;
                }
                if (need==null) continue;
                ItemResource selected = null;
                // Keep one item in each occupied cell and split spare stacks first.
                for (int j=0;j<9;j++) {
                    var source=window.getInputSlot(j);
                    if (source.amountAsInt()<=1 || !need.test(source.resource().toStack())) continue;
                    var resource=source.resource();
                    if (source.extract(resource,1,tx,AutomationType.MANUAL)==1) {
                        selected=resource;
                        break;
                    }
                }
                if (selected==null) for (var source : menu.getPlayerSlots()) {
                    var stack = source.getItem();
                    if (!stack.isEmpty() && need.test(stack) && source.mayPickup(p)) {
                        var resource = ItemResource.of(stack);
                        if (source.extract(p,resource,1,tx)==1) { selected=resource; break; }
                    }
                }
                if (selected==null) {
                    for (var candidate : need.items().toList()) {
                        var resource = ItemResource.of(candidate);
                        if (need.test(resource.toStack()) && f.massExtract(resource,1,tx)==1) {
                            selected=resource; break;
                        }
                    }
                }
                if (selected==null) missing.add(need);
                else if (slot.insert(selected,1,tx,AutomationType.MANUAL)!=1) return null;
            }
            if (missing.isEmpty()) {
                if (!craft.matches(window.asCraftingInput().input(),p.level())) return null;
                tx.commit();
            }
        }
        return missing;
    }
}
