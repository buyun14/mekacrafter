package com.mekacrafter.common;

import net.neoforged.bus.api.IEventBus;

public final class CommonBootstrap {
   private static boolean initialized;

   private CommonBootstrap() {
   }

   public static void init(IEventBus modEventBus) {
      if (!initialized) {
         initialized = true;
         net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.OnDatapackSyncEvent event) ->
            event.sendRecipes(net.minecraft.world.item.crafting.RecipeType.CRAFTING, net.minecraft.world.item.crafting.RecipeType.STONECUTTING));
         modEventBus.addListener(CommonEvents::onBuildCreativeTabContents);
      }
   }
}
