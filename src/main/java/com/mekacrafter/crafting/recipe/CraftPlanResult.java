package com.mekacrafter.crafting.recipe;

import com.mekacrafter.model.StackAmount;
import java.util.List;

public record CraftPlanResult(boolean success, CraftPlan plan, String messageKey, List<StackAmount> missing) {
   public static CraftPlanResult success(CraftPlan plan) {
      return new CraftPlanResult(true, plan, "", List.of());
   }

   public static CraftPlanResult failure(String messageKey, List<StackAmount> missing) {
      return new CraftPlanResult(false, null, messageKey, missing);
   }
}
