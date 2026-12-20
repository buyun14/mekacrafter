package com.mekacrafter.util;

import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

public final class ModLog {
   private static final Logger LOGGER = LogUtils.getLogger();

   private ModLog() {
   }

   public static void info(String message, Object... args) {
      LOGGER.info("[MekaCrafter] " + message, args);
   }

   public static void warn(String message, Object... args) {
      LOGGER.warn("[MekaCrafter] " + message, args);
   }

   public static void error(String message, Object... args) {
      LOGGER.error("[MekaCrafter] " + message, args);
   }

   public static void debug(String message, Object... args) {
      LOGGER.debug("[MekaCrafter] " + message, args);
   }
}
