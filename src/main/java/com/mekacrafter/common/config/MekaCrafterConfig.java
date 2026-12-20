package com.mekacrafter.common.config;

import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.ModConfigSpec.Builder;
import net.neoforged.neoforge.common.ModConfigSpec.IntValue;
import net.neoforged.neoforge.common.ModConfigSpec.LongValue;

public final class MekaCrafterConfig {
   public static final long DEFAULT_ENERGY_USAGE = 400L;
   public static final long DEFAULT_ENERGY_STORAGE = 10000000L;
   public static final int DEFAULT_BASE_TICKS_PER_CRAFT = 3;
   public static final int DEFAULT_JOB_OVERHEAD_TICKS = 20;
   private static final Builder BUILDER = new Builder();
   private static final LongValue ENERGY_USAGE = BUILDER.comment(
         new String[]{
            "Energy (FE) consumed per tick while the MekaCrafter is planning or crafting, before energy upgrades.",
            "Eight energy upgrades divide it by 10, like any Mekanism machine. Mekanism's Formulaic Assemblicator uses 100 FE/t."
         }
      )
      .defineInRange("energyUsagePerTick", 400L, 1L, 1000000000L);
   private static final LongValue ENERGY_STORAGE = BUILDER.comment("Energy (FE) the MekaCrafter can store, before energy upgrades.")
      .defineInRange("energyStorage", 10000000L, 1000L, Long.MAX_VALUE);
   private static final IntValue BASE_TICKS_PER_CRAFT = BUILDER.comment(
         new String[]{
            "Ticks each crafting-table or stonecutter operation takes, plus one extra tick per three occupied grid slots.",
            "A 9-ingredient recipe therefore takes base + 3 ticks. A job's duration is the sum over all its crafts."
         }
      )
      .defineInRange("baseTicksPerCraft", 3, 1, 200);
   private static final IntValue JOB_OVERHEAD_TICKS = BUILDER.comment("Fixed ticks added once per job (fetching inputs from the QIO and storing the result).")
      .defineInRange("jobOverheadTicks", 20, 0, 1200);
   public static final ModConfigSpec SPEC = BUILDER.build();

   private MekaCrafterConfig() {
   }

   public static long energyUsagePerTick() {
      return SPEC.isLoaded() ? (Long)ENERGY_USAGE.get() : 400L;
   }

   public static long energyStorage() {
      return SPEC.isLoaded() ? (Long)ENERGY_STORAGE.get() : 10000000L;
   }

   public static int baseTicksPerCraft() {
      return SPEC.isLoaded() ? (Integer)BASE_TICKS_PER_CRAFT.get() : 3;
   }

   public static int jobOverheadTicks() {
      return SPEC.isLoaded() ? (Integer)JOB_OVERHEAD_TICKS.get() : 20;
   }
}
