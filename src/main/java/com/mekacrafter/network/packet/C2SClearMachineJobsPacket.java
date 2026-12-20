package com.mekacrafter.network.packet;

import com.mekacrafter.common.content.tile.MekaCrafterBlockEntity;
import com.mekacrafter.common.inventory.MekaCrafterMenu;
import com.mekacrafter.network.ModNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;

public record C2SClearMachineJobsPacket(BlockPos pos) implements CustomPacketPayload {
   public static final Type<C2SClearMachineJobsPacket> TYPE = ModNetwork.type("clear_machine_jobs");
   public static final StreamCodec<RegistryFriendlyByteBuf, C2SClearMachineJobsPacket> STREAM_CODEC = StreamCodec.composite(
      BlockPos.STREAM_CODEC, C2SClearMachineJobsPacket::pos, C2SClearMachineJobsPacket::new
   );

   @NotNull
   public Type<? extends CustomPacketPayload> type() {
      return TYPE;
   }

   public static void handle(C2SClearMachineJobsPacket packet, IPayloadContext context) {
      if (context.player() instanceof ServerPlayer player) {
         MekaCrafterBlockEntity tile = MekaCrafterMenu.accessibleTile(player, packet.pos);
         if (tile != null && tile.canManage(player)) {
            tile.clearTerminalJobsAndReleaseInputs(player.level().getServer());
            PacketDistributor.sendToPlayer(player, S2CMachineSnapshotPacket.from(tile), new CustomPacketPayload[0]);
         }
      }
   }
}
