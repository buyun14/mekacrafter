package com.mekacrafter.client;

import com.mekacrafter.client.screen.MekaCrafterScreen;
import com.mekacrafter.common.registration.ModMenus;
import net.minecraft.world.inventory.MenuType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.common.NeoForge;

public final class ClientBootstrap {
   private static boolean initialized;

   private ClientBootstrap() {
   }

   public static void init(IEventBus modEventBus) {
      if (!initialized) {
         initialized = true;
         modEventBus.addListener(ClientBootstrap::onRegisterMenuScreens);
         NeoForge.EVENT_BUS.register(new ClientEvents());
      }
   }

   private static void onRegisterMenuScreens(RegisterMenuScreensEvent event) {
      event.register((MenuType)ModMenus.MEKACRAFTER.get(), MekaCrafterScreen::new);
   }
}
