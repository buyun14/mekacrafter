package com.mekacrafter.common.content.tile;

import com.mekacrafter.common.config.MekaCrafterConfig;
import com.mekacrafter.crafting.recipe.CraftPlan;
import com.mekacrafter.crafting.recipe.CraftStep;
import com.mekacrafter.crafting.recipe.PlannedIngredientChoice;
import java.util.HashSet;
import java.util.Set;

public final class CraftWorkModel {
   private static final int SLOTS_PER_EXTRA_TICK = 3;

   private CraftWorkModel() {
   }

   public static int ticksPerCraft(int gridSlots) {
      int slots = Math.max(1, gridSlots);
      return MekaCrafterConfig.baseTicksPerCraft() + (slots + 3 - 1) / 3;
   }

   public static long totalCrafts(CraftPlan plan) {
      long crafts = 0L;

      for (CraftStep step : plan.steps()) {
         crafts += Math.max(1L, step.craftCount());
      }

      return crafts;
   }

   public static int ticksForPlan(CraftPlan plan) {
      long ticks = MekaCrafterConfig.jobOverheadTicks();

      for (CraftStep step : plan.steps()) {
         ticks += Math.max(1L, step.craftCount()) * ticksPerCraft(occupiedSlots(step));
         if (ticks >= 2147483647L) {
            return Integer.MAX_VALUE;
         }
      }

      return (int)Math.max(1L, ticks);
   }

   public static long energyForTicks(int ticks, long energyPerTick) {
      try {
         return Math.multiplyExact(Math.max(0, ticks), Math.max(0L, energyPerTick));
      } catch (ArithmeticException overflow) {
         return Long.MAX_VALUE;
      }
   }

   private static int occupiedSlots(CraftStep step) {
      Set<Integer> slots = new HashSet<>();

      for (PlannedIngredientChoice choice : step.ingredients()) {
         slots.add(choice.slotIndex());
      }

      return Math.max(1, slots.size());
   }
}
