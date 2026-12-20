package com.mekacrafter.util;

import net.minecraft.network.chat.Component;

public final class LangKeys {
   public static final String NO_QIO_CONTEXT = key("message.no_qio_context");
   public static final String NO_QIO_FREQUENCY = key("message.no_qio_frequency");
   public static final String INVALID_AMOUNT = key("message.invalid_amount");
   public static final String UNABLE_TO_PLAN = key("message.unable_to_plan");
   public static final String NO_VALID_RECIPE = key("message.no_valid_recipe");
   public static final String NO_RESOLVABLE_VARIANT = key("message.no_resolvable_variant");
   public static final String MISSING_MATERIALS = key("message.missing_materials");
   public static final String RECIPE_CYCLE = key("message.recipe_cycle");
   public static final String PLANNER_OVER_BUDGET = key("message.planner_over_budget");
   public static final String PLANNER_RETRY_LIMIT = key("message.planner_retry_limit");
   public static final String DECOMPOSITION_LOOP_DETECTED = key("message.decomposition_loop_detected");
   public static final String UNSUPPORTED_PREVIEW_CHAIN = key("message.unsupported_preview_chain");
   public static final String EXECUTION_FAILED = key("message.execution_failed");
   public static final String JOB_REPLANNED_QIO_CHANGED = key("message.job_replanned_qio_changed");
   public static final String JOB_CANCELLED = key("message.job_cancelled");
   public static final String JOB_COMPLETED = key("message.job_completed");
   public static final String QUEUE_FULL = key("message.queue_full");
   public static final String PREVIEW_PENDING = key("message.preview_pending");
   public static final String JOB_PLANNING = key("message.job_planning");
   public static final String JOB_EXECUTING = key("message.job_executing");

   private LangKeys() {
   }

   public static String key(String path) {
      return "mekacrafter." + path;
   }

   public static Component translate(String key, Object... args) {
      return Component.translatable(key, args);
   }
}
