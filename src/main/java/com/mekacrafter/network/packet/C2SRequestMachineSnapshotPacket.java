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

public record C2SRequestMachineSnapshotPacket(BlockPos pos) implements CustomPacketPayload {
   public static final Type<C2SRequestMachineSnapshotPacket> TYPE = ModNetwork.type("request_machine_snapshot");
   public static final StreamCodec<RegistryFriendlyByteBuf, C2SRequestMachineSnapshotPacket> STREAM_CODEC = StreamCodec.composite(
      BlockPos.STREAM_CODEC, C2SRequestMachineSnapshotPacket::pos, C2SRequestMachineSnapshotPacket::new
   );

   @NotNull
   public Type<? extends CustomPacketPayload> type() {
      return TYPE;
   }

   public static void handle(C2SRequestMachineSnapshotPacket packet, IPayloadContext context) {
      if (context.player() instanceof ServerPlayer player) {
         MekaCrafterBlockEntity tile = MekaCrafterMenu.accessibleTile(player, packet.pos);
         if (tile != null) {
            PacketDistributor.sendToPlayer(player, S2CMachineSnapshotPacket.from(tile), new CustomPacketPayload[0]);
         }
      }
   }
}
