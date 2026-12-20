package com.mekacrafter.network;

import com.mekacrafter.network.packet.C2SCancelMachineJobPacket;
import com.mekacrafter.network.packet.C2SClearMachineJobsPacket;
import com.mekacrafter.network.packet.C2SClearMachineMissingPacket;
import com.mekacrafter.network.packet.C2SRequestMachineSnapshotPacket;
import com.mekacrafter.network.packet.C2SStartMachineCraftPacket;
import com.mekacrafter.network.packet.S2CJobNotificationPacket;
import com.mekacrafter.network.packet.S2CMachineSnapshotPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class ModNetwork {
   private static final String PROTOCOL_VERSION = "2";

   private ModNetwork() {
   }

   public static void register(IEventBus modEventBus) {
      modEventBus.addListener(ModNetwork::onRegisterPayloadHandlers);
   }

   public static <T extends CustomPacketPayload> Type<T> type(String path) {
      return new Type(Identifier.fromNamespaceAndPath("mekacrafter", path));
   }

   private static void onRegisterPayloadHandlers(RegisterPayloadHandlersEvent event) {
      PayloadRegistrar registrar = event.registrar(PROTOCOL_VERSION);
      com.mekacrafter.terminal.Terminal.register(registrar);
      registrar.playToServer(C2SRequestMachineSnapshotPacket.TYPE, C2SRequestMachineSnapshotPacket.STREAM_CODEC, C2SRequestMachineSnapshotPacket::handle);
      registrar.playToServer(C2SStartMachineCraftPacket.TYPE, C2SStartMachineCraftPacket.STREAM_CODEC, C2SStartMachineCraftPacket::handle);
      registrar.playToServer(C2SCancelMachineJobPacket.TYPE, C2SCancelMachineJobPacket.STREAM_CODEC, C2SCancelMachineJobPacket::handle);
      registrar.playToServer(C2SClearMachineJobsPacket.TYPE, C2SClearMachineJobsPacket.STREAM_CODEC, C2SClearMachineJobsPacket::handle);
      registrar.playToServer(C2SClearMachineMissingPacket.TYPE, C2SClearMachineMissingPacket.STREAM_CODEC, C2SClearMachineMissingPacket::handle);
      registrar.playToClient(S2CMachineSnapshotPacket.TYPE, S2CMachineSnapshotPacket.STREAM_CODEC, S2CMachineSnapshotPacket::handle);
      registrar.playToClient(S2CJobNotificationPacket.TYPE, S2CJobNotificationPacket.STREAM_CODEC, S2CJobNotificationPacket::handle);
   }
}
