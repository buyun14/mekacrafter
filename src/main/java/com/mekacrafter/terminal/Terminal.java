package com.mekacrafter.terminal;

import com.mekacrafter.common.content.tile.*;
import com.mekacrafter.common.inventory.MekaCrafterMenu;
import com.mekacrafter.crafting.job.AutoCraftJob;
import com.mekacrafter.crafting.recipe.*;
import com.mekacrafter.crafting.request.AutoCraftRequest;
import com.mekacrafter.crafting.simulation.QioInventorySnapshot;
import com.mekacrafter.model.*;
import com.mekacrafter.network.ModNetwork;
import java.util.*;
import java.util.concurrent.*;
import mekanism.common.content.qio.QIOFrequency;
import mekanism.common.inventory.container.QIOItemViewerContainer;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.*;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.transfer.item.ItemResource;

public final class Terminal {
    public enum Op { LIST, PREVIEW, ORDER, CANCEL, FILL, RESUME, STOCK, REMOVE }
    public record Request(int menu, int serial, Op op, String recipe, int count, String machine, String job) implements CustomPacketPayload {
        static final Type<Request> TYPE = ModNetwork.type("terminal");
        public Type<Request> type() { return TYPE; }
        static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.of((b,r) -> {
            b.writeVarInt(r.menu); b.writeVarInt(r.serial); b.writeEnum(r.op);
            b.writeUtf(r.recipe,512); b.writeVarInt(r.count); b.writeUtf(r.machine,512); b.writeUtf(r.job,64);
        }, b -> new Request(b.readVarInt(),b.readVarInt(),b.readEnum(Op.class),b.readUtf(512),b.readVarInt(),b.readUtf(512),b.readUtf(64)));
    }
    public record Row(String id, Component label) {
        static final StreamCodec<RegistryFriendlyByteBuf, Row> CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, Row::id, ComponentSerialization.STREAM_CODEC, Row::label, Row::new);
    }
    public record Reply(int menu, int serial, Op op, List<Row> rows) implements CustomPacketPayload {
        static final Type<Reply> TYPE = ModNetwork.type("terminal_result");
        public Type<Reply> type() { return TYPE; }
        static final StreamCodec<RegistryFriendlyByteBuf, Reply> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, Reply::menu, ByteBufCodecs.VAR_INT, Reply::serial,
            ByteBufCodecs.VAR_INT.map(i -> Op.values()[i], Op::ordinal), Reply::op,
            Row.CODEC.apply(ByteBufCodecs.list(256)), Reply::rows, Reply::new);
    }

    private static final Set<MekaCrafterBlockEntity> machines = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Map<ServerPlayer, EnumMap<Op,Long>> next = new WeakHashMap<>();
    private static final ThreadPoolExecutor previews = new ThreadPoolExecutor(0, 1, 15, TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(12), Thread.ofPlatform().daemon().name("MekaCrafter-Preview").factory());

    public static void register(PayloadRegistrar registrar) {
        registrar.playToServer(Request.TYPE, Request.CODEC, (r,c) -> {
            if (c.player() instanceof ServerPlayer p) handle(p,r);
        });
        registrar.playToClient(Reply.TYPE, Reply.CODEC, (r,c) -> com.mekacrafter.client.TerminalWindow.receive(r));
    }

    public static void track(MekaCrafterBlockEntity tile) { machines.add(tile); }
    public static boolean hasOrder(FrequencyTarget target, ItemIdentity item) {
        return machines.stream().anyMatch(t -> !t.isRemoved() && target.equals(t.getBoundFrequency())
            && t.getJobs().stream().anyMatch(j -> !j.state().isTerminal() && j.targetItem().equals(item)));
    }
    public static void clear() {
        machines.clear();
        next.clear();
        previews.getQueue().clear();
        GridFill.clear();
    }
    public static boolean canCancel(ServerPlayer p, MekaCrafterBlockEntity t, UUID id) {
        return t.getJobs().stream().anyMatch(j -> j.jobId().equals(id) &&
            (p.getUUID().equals(j.requesterId()) || p.level().getServer().getPlayerList().isOp(p.nameAndId())));
    }
    public static String key(MekaCrafterBlockEntity t) {
        return t.getLevel().dimension().identifier() + " " + t.getBlockPos().toShortString();
    }
    static QIOFrequency frequency(ServerPlayer p) {
        var menu = p.containerMenu;
        if (!menu.stillValid(p)) return null;
        if (menu instanceof MekaCrafterMenu m) return m.getTileEntity().resolveBoundFrequency(p.level().getServer())
            .map(b -> b.frequency()).orElse(null);
        if (menu instanceof QIOItemViewerContainer q && q.canPlayerAccess(p)) {
            var f = q.getFrequency();
            if (f != null && FrequencyTarget.of(f).canAccess(p.getUUID())) return f;
        }
        return null;
    }
    static List<MekaCrafterBlockEntity> available(ServerPlayer p, QIOFrequency f) {
        if (p.containerMenu instanceof MekaCrafterMenu m) return List.of(m.getTileEntity());
        var target = FrequencyTarget.of(f);
        return machines.stream().filter(t -> !t.isRemoved() && target.equals(t.getBoundFrequency())
            && t.getLevel() != null && t.getLevel().getServer() == p.level().getServer()
            && t.getLevel().hasChunkAt(t.getBlockPos()) && t.getLevel().getBlockEntity(t.getBlockPos()) == t)
            .sorted(Comparator.comparingLong(MekaCrafterBlockEntity::loadScore).thenComparing(Terminal::key)).toList();
    }
    static RecipeHolder<?> recipe(ServerPlayer p, String id) {
        var name = Identifier.tryParse(id);
        if (name == null) return null;
        var holder = p.level().recipeAccess().byKey(ResourceKey.create(Registries.RECIPE,name)).orElse(null);
        return holder != null && RecipePlanner.supportsAutoCrafting(holder.value()) ? holder : null;
    }
    static Component tr(String key, Object... args) { return Component.translatable("mekacrafter.terminal." + key,args); }
    static void send(ServerPlayer player, Request r, List<Row> rows) {
        PacketDistributor.sendToPlayer(player, new Reply(r.menu,r.serial,r.op,List.copyOf(rows.subList(0,Math.min(256,rows.size())))));
    }
    static void message(ServerPlayer p, Request r, Component label) {
        send(p,r,List.of(new Row("",label)));
        if (r.op == Op.FILL || r.op == Op.RESUME) p.sendSystemMessage(label,true);
    }
    public static void handle(ServerPlayer p, Request r) {
        if (p.containerMenu.containerId != r.menu || r.count < 1 || r.count > 9999999) return;
        long now = p.level().getGameTime();
        var limits = next.computeIfAbsent(p, ignored -> new EnumMap<>(Op.class));
        if (now < limits.getOrDefault(r.op,0L)) return;
        limits.put(r.op,now + switch (r.op) {
            case LIST, PREVIEW, FILL, RESUME -> 3;
            default -> 1;
        });
        var f = frequency(p);
        if (f == null) { message(p,r,tr("offline")); return; }
        var tiles = available(p,f);
        if (r.op == Op.LIST) {
            List<Row> rows = new ArrayList<>();
            for (var t : tiles) {
                if (rows.size()>=256) break;
                if (r.count==3) {
                    long active=t.getJobs().stream().filter(j -> !j.state().isTerminal()).count();
                    rows.add(new Row("m"+key(t), Component.literal(key(t)+" · "+active+"/24")));
                    continue;
                }
                if (r.count==4) {
                    t.listRules(rows);
                    continue;
                }
                for (var j : t.getJobs()) {
                    if (j.state().isTerminal() != (r.count==2)) continue;
                    String who = p.getUUID().equals(j.requesterId()) ? "★ " : "";
                    var owner = p.level().getServer().getPlayerList().getPlayer(j.requesterId());
                    var line = Component.literal(who+(owner == null ? j.requesterId().toString().substring(0,6) : owner.getGameProfile().name())+" ")
                        .append(j.targetItem().toStack(1).getHoverName()).append(" ×"+j.requestedAmount()+" ")
                        .append(Component.translatable("mekacrafter.gui.tag."+j.state().name().toLowerCase(Locale.ROOT)));
                    if (j.hasProgress()) line.append(" "+(100L*j.progressUnits()/j.progressTotalUnits())+"%");
                    rows.add(new Row((j.state().isTerminal() ? "h" : "j")+j.jobId(),line));
                }
            }
            if (tiles.isEmpty()) rows.add(new Row("",tr("offline")));
            send(p,r,rows);
            return;
        }
        if (r.op == Op.CANCEL) {
            for (var tile : tiles) for (var j : tile.getJobs()) {
                if (j.jobId().toString().equals(r.job) && canCancel(p,tile,j.jobId()) && !j.state().isTerminal()) {
                    tile.cancelJob(p.level().getServer(),j.jobId());
                    message(p,r,tr("cancelled"));
                    return;
                }
            }
            message(p,r,tr("denied"));
            return;
        }
        var tile = tiles.stream().filter(t -> r.machine.isEmpty() || key(t).equals(r.machine)).findFirst().orElse(null);
        if (r.op == Op.RESUME || r.op == Op.FILL) {
            if (p.containerMenu instanceof QIOItemViewerContainer q) GridFill.start(p,q,f,tile,r);
            return;
        }
        if (tile == null) { message(p,r,tr("offline")); return; }
        var holder = recipe(p,r.recipe);
        if (holder == null) { message(p,r,tr("invalid")); return; }
        ItemStack output = RecipePlanner.resultOf(holder.value());
        if (output.isEmpty()) { message(p,r,tr("invalid")); return; }
        if (r.op == Op.STOCK || r.op == Op.REMOVE) {
            message(p,r,tile.updateRule(p,r,output));
        } else if (r.op == Op.ORDER) {
            var result = tile.enqueue(p,output,r.count,r.job.equals("auto") ? "" : r.recipe);
            message(p,r,Component.translatable(result.messageKey()));
        } else {
            preview(p,r,tile,f,output);
        }
    }

    private static void preview(ServerPlayer p, Request r, MekaCrafterBlockEntity tile, QIOFrequency f, ItemStack output) {
        if (previews.getQueue().remainingCapacity()==0) { message(p,r,tr("busy")); return; }
        var snapshot = QioInventorySnapshot.fromFrequency(f);
        var request = new AutoCraftRequest(ItemIdentity.of(output),r.count,r.job.equals("auto") ? "" : r.recipe);
        var level = p.level();
        var server = level.getServer();
        var menu = p.containerMenu;
        long stored = f.getStored(ItemResource.of(output));
        int cost = tile.costPerTick();
        var queue = tile.previewQueue();
        previews.execute(() -> {
            List<Row> rows = new ArrayList<>();
            try {
                var result = new RecipePlanner(level,200000,250_000_000L).planSnapshotAware(request,snapshot,queue);
                if (result.success()) {
                    int ticks = CraftWorkModel.ticksForPlan(result.plan());
                    long actual = result.plan().netDeltas().stream().filter(d -> d.stack().equals(request.target()))
                        .mapToLong(d -> d.amount()).sum();
                    rows.add(new Row("",tr("estimate",stored,actual,ticks/20.0,CraftWorkModel.energyForTicks(ticks,cost))));
                    for (var d : result.plan().netDeltas()) if (d.amount()<0)
                        rows.add(new Row("",Component.literal("−"+(-d.amount())+" ").append(d.stack().toStack(1).getHoverName())));
                    for (var step : result.plan().steps())
                        rows.add(new Row("",Component.literal("→ "+step.craftCount()+" × ").append(step.output().toStack(1).getHoverName())));
                } else {
                    rows.add(new Row("",Component.translatable(result.messageKey())));
                    for (var d : result.missing()) rows.add(new Row("",tr("need",d.displayNameOrFallback(),d.amount())));
                }
            } catch (RuntimeException ex) {
                rows.clear();
                rows.add(new Row("",tr("invalid")));
            }
            server.execute(() -> {
                if (p.containerMenu == menu && frequency(p)==f && !tile.isRemoved()) send(p,r,rows);
            });
        });
    }
}
