package com.mekacrafter.network.packet;

import com.mekacrafter.client.MachineClientState;
import com.mekacrafter.common.content.tile.MekaCrafterBlockEntity;
import com.mekacrafter.crafting.job.AutoCraftJob;
import com.mekacrafter.model.StackAmount;
import com.mekacrafter.network.ModNetwork;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;

public record S2CMachineSnapshotPacket(
   BlockPos pos,
   List<AutoCraftJob> jobs,
   String statusKey,
   String frequencyName,
   ItemStack currentRecipe,
   int currentRecipeIndex,
   int currentRecipeTotal,
   int recipeProgress,
   int recipeProgressTotal,
   int overallProgress,
   int overallProgressTotal,
   List<StackAmount> missing
) implements CustomPacketPayload {
   public static final Type<S2CMachineSnapshotPacket> TYPE = ModNetwork.type("machine_snapshot");
   public static final StreamCodec<RegistryFriendlyByteBuf, S2CMachineSnapshotPacket> STREAM_CODEC = StreamCodec.of(
      S2CMachineSnapshotPacket::encode, S2CMachineSnapshotPacket::decode
   );

   public static S2CMachineSnapshotPacket from(MekaCrafterBlockEntity tile) {
      return new S2CMachineSnapshotPacket(
         tile.getBlockPos(),
         tile.getJobs(),
         tile.getStatusMessageKey(),
         tile.getBoundFrequency() == null ? "" : tile.getBoundFrequency().name(),
         tile.getCurrentRecipeOutput(),
         tile.getCurrentRecipeIndex(),
         tile.getCurrentRecipeTotal(),
         tile.getCurrentRecipeProgress(),
         tile.getCurrentRecipeProgressRequired(),
         tile.getOverallProgressUnits(),
         tile.getOverallProgressRequired(),
         tile.getLastMissingStacks()
      );
   }

   @NotNull
   public Type<? extends CustomPacketPayload> type() {
      return TYPE;
   }

   private static void encode(RegistryFriendlyByteBuf buffer, S2CMachineSnapshotPacket packet) {
      buffer.writeBlockPos(packet.pos);
      AutoCraftJob.STREAM_CODEC.apply(net.minecraft.network.codec.ByteBufCodecs.list(8192)).encode(buffer, packet.jobs);
      buffer.writeUtf(packet.statusKey);
      buffer.writeUtf(packet.frequencyName);
      ItemStack.OPTIONAL_STREAM_CODEC.encode(buffer, packet.currentRecipe);
      buffer.writeVarInt(packet.currentRecipeIndex);
      buffer.writeVarInt(packet.currentRecipeTotal);
      buffer.writeVarInt(packet.recipeProgress);
      buffer.writeVarInt(packet.recipeProgressTotal);
      buffer.writeVarInt(packet.overallProgress);
      buffer.writeVarInt(packet.overallProgressTotal);
      StackAmount.STREAM_CODEC.apply(net.minecraft.network.codec.ByteBufCodecs.list(8192)).encode(buffer, packet.missing);
   }

   private static S2CMachineSnapshotPacket decode(RegistryFriendlyByteBuf buffer) {
      return new S2CMachineSnapshotPacket(
         buffer.readBlockPos(),
         AutoCraftJob.STREAM_CODEC.apply(net.minecraft.network.codec.ByteBufCodecs.list(8192)).decode(buffer),
         buffer.readUtf(),
         buffer.readUtf(),
         (ItemStack)ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer),
         buffer.readVarInt(),
         buffer.readVarInt(),
         buffer.readVarInt(),
         buffer.readVarInt(),
         buffer.readVarInt(),
         buffer.readVarInt(),
         StackAmount.STREAM_CODEC.apply(net.minecraft.network.codec.ByteBufCodecs.list(8192)).decode(buffer)
      );
   }

   public static void handle(S2CMachineSnapshotPacket packet, IPayloadContext context) {
      MachineClientState.put(
         new MachineClientState.Snapshot(
            packet.pos,
            packet.jobs,
            packet.statusKey,
            packet.frequencyName,
            packet.currentRecipe,
            packet.currentRecipeIndex,
            packet.currentRecipeTotal,
            packet.recipeProgress,
            packet.recipeProgressTotal,
            packet.overallProgress,
            packet.overallProgressTotal,
            packet.missing
         )
      );
   }
}
