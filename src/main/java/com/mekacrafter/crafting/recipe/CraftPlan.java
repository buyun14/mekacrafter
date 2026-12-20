package com.mekacrafter.crafting.recipe;

import com.mekacrafter.model.StackAmount;
import java.util.List;

public record CraftPlan(List<CraftStep> steps, List<StackAmount> netDeltas) {
   public int stepCount() {
      return this.steps.size();
   }
}
