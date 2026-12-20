package com.mekacrafter.crafting.planning;

import com.mekacrafter.util.ModLog;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.NotNull;

public class PlanningTaskManagerRegistry {
   private static volatile PlanningTaskManagerRegistry instance;
   private final Map<String, PlanningTaskManager> managersByLevel = new HashMap<>();

   private PlanningTaskManagerRegistry() {
   }

   public static PlanningTaskManagerRegistry getInstance() {
      if (instance == null) {
         synchronized (PlanningTaskManagerRegistry.class) {
            if (instance == null) {
               instance = new PlanningTaskManagerRegistry();
            }
         }
      }

      return instance;
   }

   public synchronized PlanningTaskManager getManagerForLevel(@NotNull ServerLevel level) {
      String levelKey = level.dimension().identifier().toString();
      return this.managersByLevel.computeIfAbsent(levelKey, key -> {
         PlanningTaskManager manager = new PlanningTaskManager(level);
         ModLog.info("Created PlanningTaskManager for level {}", key);
         return manager;
      });
   }

   public synchronized void shutdown() {
      this.managersByLevel.values().forEach(PlanningTaskManager::shutdown);
      this.managersByLevel.clear();
      ModLog.info("PlanningTaskManagerRegistry shutdown complete");
   }
}
