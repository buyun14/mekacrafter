package com.mekacrafter.crafting.request;

import com.mekacrafter.model.ItemIdentity;
import net.minecraft.world.item.ItemStack;

public record AutoCraftRequest(ItemIdentity target, long amount, String recipe) {
   public AutoCraftRequest(ItemIdentity target, long amount) { this(target, amount, ""); }

   public static AutoCraftRequest fromStack(ItemStack stack, long amount) {
      return new AutoCraftRequest(ItemIdentity.of(stack), amount);
   }
}
