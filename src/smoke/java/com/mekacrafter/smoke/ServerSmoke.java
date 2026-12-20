package com.mekacrafter.smoke;

import com.mekacrafter.terminal.Terminal;
import mekanism.common.inventory.container.SelectedWindowData;
import com.mekacrafter.common.content.tile.MekaCrafterBlockEntity;
import com.mekacrafter.common.registration.ModBlocks;
import com.mekacrafter.common.registration.ModDataComponents;
import com.mekacrafter.crafting.recipe.RecipePlanner;
import com.mekacrafter.crafting.request.AutoCraftRequest;
import com.mekacrafter.crafting.simulation.QioInventorySnapshot;
import com.mekacrafter.model.FrequencyTarget;
import com.mekacrafter.model.ItemIdentity;
import com.mekacrafter.compat.mekanism.qio.QioFrequencyBridge;
import com.mekacrafter.crafting.execution.ReservedInputBuffer;
import com.mekacrafter.crafting.recipe.CraftPlan;
import com.mekacrafter.model.StackAmount;
import mekanism.common.content.qio.QIOFrequency;
import mekanism.common.content.qio.QIODriveData.QIODriveKey;
import mekanism.common.registries.MekanismBlocks;
import mekanism.common.registries.MekanismItems;
import mekanism.common.tile.qio.TileEntityQIODriveArray;
import net.neoforged.neoforge.transfer.item.ItemResource;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

@EventBusSubscriber(modid = "mekacrafter")
public final class ServerSmoke {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    @SubscribeEvent
    public static void test(ServerStartedEvent event) {
        check(com.mekacrafter.client.Pinyin.matches("高级控制电路","gjkzdl"), "initials");
        check(com.mekacrafter.client.Pinyin.matches("高级控制电路","gao ji kong zhi dian lu"), "pinyin");
        check(!com.mekacrafter.client.Pinyin.matches("钻石","tie"), "unrelated search");
        var level = event.getServer().overworld();
        var player = FakePlayerFactory.getMinecraft(level);
        var state = ModBlocks.MEKACRAFTER.value().defaultBlockState();
        check(level.recipeAccess().getRecipes().stream().anyMatch(recipe -> recipe.id().identifier().toString().equals("mekacrafter:mekacrafter")
            && RecipePlanner.resultOf(recipe.value()).is(ModBlocks.MEKACRAFTER.asItem())), "machine recipe");
        var machine = new MekaCrafterBlockEntity(BlockPos.ZERO, state);
        machine.setLevel(level);
        var frequency = new FrequencyTarget("smoke", false, player.getUUID());
        machine.bindToPlayerFrequency(player, frequency);
        var target = new ItemStack(Items.CRAFTING_TABLE);
        check(machine.enqueue(player, target, 1,"minecraft:crafting_table").accepted(), "enqueue");
        var tag = machine.saveWithFullMetadata(level.registryAccess());
        var restored = (MekaCrafterBlockEntity) BlockEntity.loadStatic(BlockPos.ZERO, state, tag, level.registryAccess());
        check(restored != null && frequency.equals(restored.getBoundFrequency()) && restored.getJobs().size() == 1, "save/load");
        var buffer = new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(), level.registryAccess(),
            net.neoforged.neoforge.network.connection.ConnectionType.NEOFORGE);
        try {
            var codec = com.mekacrafter.network.packet.S2CMachineSnapshotPacket.STREAM_CODEC;
            codec.encode(buffer, com.mekacrafter.network.packet.S2CMachineSnapshotPacket.from(restored));
            var decoded = codec.decode(buffer);
            check(decoded.jobs().getFirst().jobId().equals(machine.getJobs().getFirst().jobId()) && decoded.jobs().getFirst().recipe().equals("minecraft:crafting_table") && !buffer.isReadable(), "job packet");
        } finally {
            buffer.release();
        }
        var planner = new RecipePlanner(level, 1_000_000, 5_000_000_000L);
        var logs = QioInventorySnapshot.ofCounts(Map.of(ItemIdentity.of(new ItemStack(Items.OAK_LOG)), 1L), 1024, 128);
        var request = AutoCraftRequest.fromStack(target, 1);
        var plan = planner.planSnapshotAware(request, logs, List.of());
        check(plan.success() && plan.plan().stepCount() == 2, "log -> planks -> crafting table " + plan);
        check(!planner.planSnapshotAware(new AutoCraftRequest(request.target(),1,"minecraft:oak_planks"),logs,List.of()).success(),"recipe lock");
        check(planner.planSnapshotAware(new AutoCraftRequest(request.target(),1,"minecraft:crafting_table"),logs,List.of()).success(),"selected recipe");
        var empty = QioInventorySnapshot.ofCounts(Map.of(), 1024, 128);
        check(!planner.planSnapshotAware(request, empty, List.of()).success(), "empty inventory");
        var stone = QioInventorySnapshot.ofCounts(Map.of(ItemIdentity.of(new ItemStack(Items.STONE)), 1L), 1024, 128);
        var slabs = planner.planSnapshotAware(AutoCraftRequest.fromStack(new ItemStack(Items.STONE_SLAB), 2), stone, List.of());
        check(slabs.success(), "stonecutting " + slabs);
        var array = new TileEntityQIODriveArray(BlockPos.ZERO, MekanismBlocks.QIO_DRIVE_ARRAY.value().defaultBlockState());
        array.setLevel(level);
        var qio = new QIOFrequency(frequency.name(), player.getUUID(), frequency.security());
        qio.setRegistries(level.registryAccess());
        array.getDriveSlots().getFirst().setContents(ItemResource.of(MekanismItems.BASE_QIO_DRIVE.value()), 1L, null);
        qio.addDrive(new QIODriveKey(array, 0), ItemResource.of(MekanismItems.BASE_QIO_DRIVE.value()));
        var bridge = new QioFrequencyBridge(frequency, qio);
        var log = ItemIdentity.of(new ItemStack(Items.OAK_LOG));
        long capacity = qio.getTotalItemCountCapacity();
        check(capacity > 0 && ReservedInputBuffer.release(bridge, Map.of(log, 1L)), "drive insert");
        var inputs = ReservedInputBuffer.reserveInputs(plan.plan(), bridge);
        check(inputs.success() && qio.getTotalItemCount() == 0, "reserve");
        var overflow = new CraftPlan(List.of(), List.of(new StackAmount(log, 1), new StackAmount(request.target(), capacity)));
        check(!ReservedInputBuffer.commitOutputs(overflow, bridge).success() && qio.getTotalItemCount() == 0, "partial output rollback");
        check(ReservedInputBuffer.release(bridge, inputs.reserved()) && bridge.createSnapshot().get(log) == 1, "refund");
        check(ReservedInputBuffer.reserveInputs(plan.plan(), bridge).success(), "second reserve");
        check(ReservedInputBuffer.commitOutputs(plan.plan(), bridge).success() && bridge.createSnapshot().get(request.target()) == 1, "output");
        check(!ReservedInputBuffer.release(bridge, Map.of(log, capacity)) && qio.getTotalItemCount() == 1, "partial refund rollback");
        var dashboard = new mekanism.common.tile.qio.TileEntityQIODashboard(BlockPos.ZERO,MekanismBlocks.QIO_DASHBOARD.defaultState());
        dashboard.setLevel(level);
        var qmenu = new mekanism.common.inventory.container.tile.QIODashboardContainer(4,player.getInventory(),dashboard,false,
            mekanism.common.network.to_client.qio.BulkQIOData.INITIAL_SERVER);
        var window = qmenu.getCraftingWindow(0);
        var tableRecipe = (net.minecraft.world.item.crafting.CraftingRecipe)level.recipeAccess().getRecipes().stream()
            .filter(r -> r.id().identifier().toString().equals("minecraft:crafting_table")).findFirst().orElseThrow().value();
        var planks = ItemIdentity.of(new ItemStack(Items.OAK_PLANKS));
        window.getInputSlot(0).setContents(ItemResource.of(Items.OAK_PLANKS),1L,null);
        player.getInventory().setItem(2,new ItemStack(Items.OAK_PLANKS));
        check(ReservedInputBuffer.release(bridge,Map.of(planks,1L)), "stage fill");
        check(com.mekacrafter.terminal.GridFill.fill(player,qmenu,qio,window,tableRecipe).size()==1,"one plank missing");
        check(player.getInventory().getItem(2).getCount()==1 && bridge.createSnapshot().get(planks)==1 && window.getInputSlot(1).isEmpty(),"rollback grid");
        check(ReservedInputBuffer.release(bridge,Map.of(planks,2L)), "stage remaining");
        check(com.mekacrafter.terminal.GridFill.fill(player,qmenu,qio,window,tableRecipe).isEmpty(),"fill recipe");
        check(player.getInventory().getItem(2).isEmpty() && bridge.createSnapshot().get(planks)==1 && tableRecipe.matches(window.asCraftingInput().input(),level),"grid priority");
        qmenu.removed(player);
        var lookup = mekanism.common.lib.frequency.FrequencyTypes.QIO.getLookup(player.getUUID(), frequency.security());
        lookup.addFrequency(qio);
        check(ReservedInputBuffer.release(bridge, Map.of(log, 1L)), "restock");
        var pos = new BlockPos(0, 250, 0);
        check(level.isEmptyBlock(pos), "test needs air");
        level.setBlockAndUpdate(pos, state);
        try {
            var live = (MekaCrafterBlockEntity) level.getBlockEntity(pos);
            check(level.getCapability(mekanism.common.capabilities.Capabilities.ENERGY.block(), pos, net.minecraft.core.Direction.NORTH) != null, "external energy capability");
            live.bindToPlayerFrequency(player, frequency);
            var menu = new com.mekacrafter.common.inventory.MekaCrafterMenu(1, player.getInventory(), live);
            check(menu.getTileEntity() == live, "menu tile");
            menu.removed(player);
            live.getEnergyContainer().setEnergy(1_000_000L, null);
            check(live.enqueueCraftWithStatus(player, target, 1).accepted(), "live enqueue");
            for (int tick = 0; tick < 1000 && !live.getJobs().getFirst().state().isTerminal(); tick++) {
                mekanism.common.tile.base.TileEntityMekanism.tickServer(level, pos, live.getBlockState(), live);
                java.util.concurrent.locks.LockSupport.parkNanos(2_000_000L);
            }
            check(live.getJobs().getFirst().state() == com.mekacrafter.crafting.job.JobState.COMPLETED, "live job " + live.getStatusMessageKey());
            check(live.getEnergyContainer().getAmountAsLong() < 1_000_000L, "energy consumed");
            check(bridge.createSnapshot().get(request.target()) == 2 && bridge.createSnapshot().get(log) == 0, "live QIO output");
            check(ReservedInputBuffer.release(bridge, Map.of(log, 1L)), "restock for cancel");
            live.getEnergyContainer().setEnergy(0, null);
            check(live.enqueueCraftWithStatus(player, target, 1).accepted(), "enqueue cancel");
            for (int tick = 0; tick < 1000 && bridge.createSnapshot().get(log) > 0; tick++) {
                mekanism.common.tile.base.TileEntityMekanism.tickServer(level, pos, live.getBlockState(), live);
                java.util.concurrent.locks.LockSupport.parkNanos(2_000_000L);
            }
            check(bridge.createSnapshot().get(log) == 0 && !live.canRebind(player), "reserved while unpowered");
            var drops = net.minecraft.world.level.block.Block.getDrops(live.getBlockState(), level, pos, live);
            check(drops.size() == 1 && frequency.equals(drops.getFirst().get(ModDataComponents.BOUND_FREQUENCY)), "frequency drop");
            var refund = drops.getFirst().get(ModDataComponents.RESERVED_INPUTS);
            check(refund != null && refund.size() == 1 && refund.getFirst().stack().equals(log) && refund.getFirst().amount() == 1, "reserved drop");
            check(live.cancelJob(event.getServer(), live.getJobs().stream().filter(job -> !job.state().isTerminal()).findFirst().orElseThrow().jobId()), "cancel");
            check(bridge.createSnapshot().get(log) == 1 && live.canRebind(player), "cancel refund");

            // Place the dashboard in a different dimension and close the menu while
            // planks are being produced. A fresh menu may then resume exactly once.
            var remote=event.getServer().getLevel(net.minecraft.world.level.Level.NETHER);
            var remotePos=new BlockPos(0,245,0);
            check(remote!=null && remote.isEmptyBlock(remotePos),"remote test needs air");
            remote.setBlockAndUpdate(remotePos,MekanismBlocks.QIO_DASHBOARD.defaultState());
            var viewer=FakePlayerFactory.getMinecraft(remote);
            viewer.setPos(0.5,245,1.5);
            try {
                var panel=(mekanism.common.tile.qio.TileEntityQIODashboard)remote.getBlockEntity(remotePos);
                panel.setFrequency(mekanism.common.lib.frequency.FrequencyTypes.QIO,
                    new mekanism.common.lib.frequency.Frequency.FrequencyIdentity(frequency.name(),frequency.security(),viewer.getUUID()),viewer.getUUID());
                check(panel.getFrequency()==qio,"shared frequency");
                var selected=new SelectedWindowData(SelectedWindowData.WindowType.CRAFTING,(byte)0);
                var first=new mekanism.common.inventory.container.tile.QIODashboardContainer(5,viewer.getInventory(),panel,false,
                    mekanism.common.network.to_client.qio.BulkQIOData.INITIAL_SERVER);
                first.setSelectedWindow(viewer.getUUID(),selected);
                viewer.containerMenu=first;
                Terminal.handle(viewer,new Terminal.Request(5,1,Terminal.Op.FILL,"minecraft:crafting_table",1,"",""));
                check(live.getJobs().stream().anyMatch(job -> !job.state().isTerminal() && job.targetItem().equals(planks)), "ingredient job");
                first.removed(viewer);
                viewer.containerMenu=viewer.inventoryMenu;
                live.getEnergyContainer().setEnergy(1_000_000L,null);
                for (int tick=0;tick<1000 && bridge.createSnapshot().get(planks)<4;tick++) {
                    mekanism.common.tile.base.TileEntityMekanism.tickServer(level,pos,live.getBlockState(),live);
                    java.util.concurrent.locks.LockSupport.parkNanos(2_000_000L);
                }
                check(bridge.createSnapshot().get(planks)==5 && panel.getCraftingWindows()[0].getInputSlot(0).isEmpty(),"materials remain in QIO");
                var portable=new ItemStack(MekanismItems.PORTABLE_QIO_DASHBOARD.value());
                portable.set(mekanism.common.registries.MekanismDataComponents.QIO_FREQUENCY.value(),new mekanism.common.component.FrequencyAware<>(qio));
                var hand=net.minecraft.world.InteractionHand.MAIN_HAND;
                viewer.setItemInHand(hand,portable);
                var access=mekanism.common.util.ItemAccessUtils.playerHandAccess(viewer,hand);
                var second=new mekanism.common.inventory.container.item.PortableQIODashboardContainer(6,viewer.getInventory(),hand,access,false,
                    mekanism.common.network.to_client.qio.BulkQIOData.INITIAL_SERVER);
                second.setSelectedWindow(viewer.getUUID(),selected);
                viewer.containerMenu=second;
                Terminal.handle(viewer,new Terminal.Request(6,2,Terminal.Op.RESUME,"",1,"",""));
                check(bridge.createSnapshot().get(planks)==1 && tableRecipe.matches(second.getCraftingWindow(0).asCraftingInput().input(),remote),"resume after close");
                second.removed(viewer);
            } finally {
                viewer.containerMenu=viewer.inventoryMenu;
                remote.removeBlock(remotePos,false);
            }
        } finally {
            level.removeBlock(pos, false);
            lookup.remove(frequency.name(), player.getUUID());
        }
        try {
            java.nio.file.Files.writeString(java.nio.file.Path.of("passed.txt"), "MEKACRAFTER_SMOKE_PASS");
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        System.out.println("MEKACRAFTER_SMOKE_PASS");
        event.getServer().halt(false);
    }
}
