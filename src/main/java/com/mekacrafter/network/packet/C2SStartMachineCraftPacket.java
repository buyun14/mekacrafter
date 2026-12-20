package com.mekacrafter.network.packet;

import com.mekacrafter.common.content.tile.MekaCrafterBlockEntity;
import com.mekacrafter.common.inventory.MekaCrafterMenu;
import com.mekacrafter.crafting.job.JobState;
import com.mekacrafter.model.ItemIdentity;
import com.mekacrafter.network.ModNetwork;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;

public record C2SStartMachineCraftPacket(BlockPos pos, ItemIdentity target, long amount) implements CustomPacketPayload {
   public static final Type<C2SStartMachineCraftPacket> TYPE = ModNetwork.type("start_machine_craft");
   public static final StreamCodec<RegistryFriendlyByteBuf, C2SStartMachineCraftPacket> STREAM_CODEC = StreamCodec.composite(
      BlockPos.STREAM_CODEC,
      C2SStartMachineCraftPacket::pos,
      ItemIdentity.STREAM_CODEC,
      C2SStartMachineCraftPacket::target,
      ByteBufCodecs.VAR_LONG,
      C2SStartMachineCraftPacket::amount,
      C2SStartMachineCraftPacket::new
   );

   @NotNull
   public Type<? extends CustomPacketPayload> type() {
      return TYPE;
   }

   public static void handle(C2SStartMachineCraftPacket packet, IPayloadContext context) {
      if (context.player() instanceof ServerPlayer player) {
         MekaCrafterBlockEntity tile = MekaCrafterMenu.accessibleTile(player, packet.pos);
         if (tile != null) {
            MekaCrafterBlockEntity.EnqueueResult result = tile.enqueueCraftWithStatus(player, packet.target.toStack(1), packet.amount);
            PacketDistributor.sendToPlayer(player, S2CMachineSnapshotPacket.from(tile), new CustomPacketPayload[0]);
            if (!result.accepted()) {
               PacketDistributor.sendToPlayer(
                  player,
                  new S2CJobNotificationPacket(packet.target.toStack(1), packet.amount, JobState.FAILED, result.messageKey(), List.of()),
                  new CustomPacketPayload[0]
               );
            }
         }
      }
   }
}
