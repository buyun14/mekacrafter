package com.mekacrafter.client;

import com.mekacrafter.compat.mekanism.client.CraftableItemCatalog;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut;

public final class ClientEvents {
   @SubscribeEvent
   public void recipes(net.neoforged.neoforge.client.event.RecipesReceivedEvent event) {
      CraftableItemCatalog.rebuild(event.getRecipeMap());
   }

   @SubscribeEvent
   public void onClientLogout(LoggingOut event) {
      MachineClientState.clear();
      CraftableItemCatalog.rebuild(net.minecraft.world.item.crafting.RecipeMap.EMPTY);
   }
}
