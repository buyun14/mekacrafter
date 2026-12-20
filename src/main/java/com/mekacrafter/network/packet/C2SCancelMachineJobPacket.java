package com.mekacrafter.network.packet;

import com.mekacrafter.common.content.tile.MekaCrafterBlockEntity;
import com.mekacrafter.common.inventory.MekaCrafterMenu;
import com.mekacrafter.network.ModNetwork;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;

public record C2SCancelMachineJobPacket(BlockPos pos, UUID jobId) implements CustomPacketPayload {
   public static final Type<C2SCancelMachineJobPacket> TYPE = ModNetwork.type("cancel_machine_job");
   public static final StreamCodec<RegistryFriendlyByteBuf, C2SCancelMachineJobPacket> STREAM_CODEC = StreamCodec.composite(
      BlockPos.STREAM_CODEC, C2SCancelMachineJobPacket::pos, UUIDUtil.STREAM_CODEC, C2SCancelMachineJobPacket::jobId, C2SCancelMachineJobPacket::new
   );

   @NotNull
   public Type<? extends CustomPacketPayload> type() {
      return TYPE;
   }

   public static void handle(C2SCancelMachineJobPacket packet, IPayloadContext context) {
      if (context.player() instanceof ServerPlayer player) {
         MekaCrafterBlockEntity tile = MekaCrafterMenu.accessibleTile(player, packet.pos);
         if (tile != null && com.mekacrafter.terminal.Terminal.canCancel(player, tile, packet.jobId) && tile.cancelJob(player.level().getServer(), packet.jobId)) {
            PacketDistributor.sendToPlayer(player, S2CMachineSnapshotPacket.from(tile), new CustomPacketPayload[0]);
         }
      }
   }
}
