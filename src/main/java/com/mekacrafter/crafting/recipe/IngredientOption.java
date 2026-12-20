package com.mekacrafter.crafting.recipe;

import com.mekacrafter.model.ItemIdentity;

public record IngredientOption(ItemIdentity item, long directAvailable, int directSupportScore, int craftDepth, int stableIndex) {
   public boolean hasDirectStock(long requiredAmount) {
      return this.directAvailable >= requiredAmount;
   }

   public boolean hasAnyDirectStock() {
      return this.directAvailable > 0L;
   }

   public boolean isCraftable() {
      return this.craftDepth > 0;
   }
}
