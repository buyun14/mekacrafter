package com.mekacrafter.crafting.recipe;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

final class IngredientOptionSelector {
   private static final int MAX_DEPTH_SCORE = 10000;

   private IngredientOptionSelector() {
   }

   static List<IngredientOption> prioritize(List<IngredientOption> options, long requiredAmount, int maxOptions) {
      List<IngredientOption> sorted = new ArrayList<>(options);
      sorted.sort(
         Comparator.<IngredientOption>comparingInt(option -> option.hasDirectStock(requiredAmount) ? 0 : 1)
            .thenComparingInt(option -> option.hasAnyDirectStock() ? 0 : 1)
            .thenComparingLong(option -> -option.directAvailable())
            .thenComparingInt(option -> -option.directSupportScore())
            .thenComparingInt(option -> selectionDepthScore(option, requiredAmount))
            .thenComparingInt(IngredientOption::stableIndex)
            .thenComparing(option -> option.item().itemId().toString())
      );
      return sorted.size() > maxOptions ? List.copyOf(sorted.subList(0, maxOptions)) : List.copyOf(sorted);
   }

   static int selectionDepthScore(IngredientOption option, long requiredAmount) {
      if (option.hasDirectStock(requiredAmount)) {
         return -2;
      } else if (option.hasAnyDirectStock()) {
         return -1;
      } else {
         return option.isCraftable() ? option.craftDepth() : 10000;
      }
   }
}
