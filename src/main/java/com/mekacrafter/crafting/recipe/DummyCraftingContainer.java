package com.mekacrafter.crafting.recipe;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.TransientCraftingContainer;
import net.minecraft.world.item.ItemStack;

final class DummyCraftingContainer extends TransientCraftingContainer {
   private static final AbstractContainerMenu DUMMY_MENU = new AbstractContainerMenu(null, -1) {
      public ItemStack quickMoveStack(Player player, int index) {
         return ItemStack.EMPTY;
      }

      public boolean stillValid(Player player) {
         return false;
      }
   };

   DummyCraftingContainer() {
      super(DUMMY_MENU, 3, 3);
   }
}
