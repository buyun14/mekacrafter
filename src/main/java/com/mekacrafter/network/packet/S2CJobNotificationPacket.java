package com.mekacrafter.network.packet;

import com.mekacrafter.client.ClientNotifications;
import com.mekacrafter.crafting.job.JobState;
import com.mekacrafter.model.StackAmount;
import com.mekacrafter.network.ModNetwork;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;

public record S2CJobNotificationPacket(ItemStack target, long amount, JobState state, String detailMessageKey, List<StackAmount> missing)
   implements CustomPacketPayload {
   public static final Type<S2CJobNotificationPacket> TYPE = ModNetwork.type("job_notification");
   public static final StreamCodec<RegistryFriendlyByteBuf, S2CJobNotificationPacket> STREAM_CODEC = StreamCodec.composite(
      ItemStack.OPTIONAL_STREAM_CODEC,
      S2CJobNotificationPacket::target,
      ByteBufCodecs.VAR_LONG,
      S2CJobNotificationPacket::amount,
      JobState.STREAM_CODEC,
      S2CJobNotificationPacket::state,
      ByteBufCodecs.STRING_UTF8,
      S2CJobNotificationPacket::detailMessageKey,
      StackAmount.STREAM_CODEC.apply(ByteBufCodecs.list()),
      S2CJobNotificationPacket::missing,
      S2CJobNotificationPacket::new
   );

   @NotNull
   public Type<? extends CustomPacketPayload> type() {
      return TYPE;
   }

   public static void handle(S2CJobNotificationPacket packet, IPayloadContext context) {
      ClientNotifications.showJobFinishedToast(packet.target, packet.amount, packet.state, packet.detailMessageKey, packet.missing);
   }
}
