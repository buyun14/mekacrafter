package com.mekacrafter.crafting.planning;

import com.mekacrafter.crafting.job.AutoCraftJob;
import com.mekacrafter.crafting.recipe.CraftPlanResult;
import com.mekacrafter.crafting.recipe.RecipePlanner;
import com.mekacrafter.crafting.request.AutoCraftRequest;
import com.mekacrafter.crafting.simulation.QioInventorySnapshot;
import com.mekacrafter.util.ModLog;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.NotNull;

public class PlanningTaskManager {
   private static final int ASYNC_PLAN_MAX_OPERATIONS = 16777216;
   private static final long ASYNC_PLAN_MAX_TIME_NANOS = 60000000000L;
   private static final long ORPHAN_RESULT_TTL_MILLIS = 600000L;
   private final ScheduledExecutorService executor;
   private final Map<UUID, PlanningTask> activeTasks = new ConcurrentHashMap<>();
   private final Map<UUID, Long> completedAtMillis = new ConcurrentHashMap<>();
   private final Level level;
   private volatile boolean shutdown = false;

   public PlanningTaskManager(@NotNull Level level) {
      this.level = level;
      this.executor = Executors.newScheduledThreadPool(1, runnable -> {
         Thread thread = new Thread(runnable, "MekaCrafter-Planner");
         thread.setDaemon(true);
         return thread;
      });
   }

   public UUID submitPlanningTask(
      @NotNull UUID jobId, @NotNull AutoCraftRequest request, @NotNull QioInventorySnapshot snapshot, @NotNull List<AutoCraftJob> queuedJobs
   ) {
      if (this.shutdown) {
         ModLog.warn("PlanningTaskManager is shutdown, cannot submit new task");
         return null;
      } else {
         UUID taskId = UUID.randomUUID();
         List<AutoCraftJob> jobsCopy = new ArrayList<>(queuedJobs);
         CompletableFuture<CraftPlanResult> future = new CompletableFuture<>();
         this.executor
            .submit(
               () -> {
                  try {
                     if (!this.shutdown && !future.isCancelled()) {
                        ModLog.info("Planning {} x{} in the background...", request.target().itemId(), request.amount());
                        long startNanos = System.nanoTime();
                        RecipePlanner planner = new RecipePlanner(this.level, 16777216, 60000000000L);
                        CraftPlanResult result = planner.planSnapshotAware(request, snapshot, jobsCopy);
                        if (!future.isCancelled()) {
                           future.complete(result);
                           ModLog.info(
                              "Planning of {} x{} finished in {} ms: {}",
                              request.target().itemId(),
                              request.amount(),
                              (System.nanoTime() - startNanos) / 1000000L,
                              result.success() ? "plan ready" : result.messageKey()
                           );
                        }

                        return;
                     }
                  } catch (Exception e) {
                     ModLog.error("Planning task {} threw exception", e, taskId);
                     if (!future.isCancelled()) {
                        future.completeExceptionally(e);
                     }

                     return;
                  } finally {
                     this.completedAtMillis.put(taskId, System.currentTimeMillis());
                  }
               }
            );
         PlanningTask task = new PlanningTask(taskId, jobId, future);
         this.activeTasks.put(taskId, task);
         this.purgeOrphanedResults();
         return taskId;
      }
   }

   public boolean hasTask(@NotNull UUID taskId) {
      return this.activeTasks.containsKey(taskId);
   }

   private void purgeOrphanedResults() {
      long now = System.currentTimeMillis();

      for (Entry<UUID, Long> entry : this.completedAtMillis.entrySet()) {
         if (now - entry.getValue() > 600000L) {
            this.completedAtMillis.remove(entry.getKey());
            PlanningTask orphan = this.activeTasks.remove(entry.getKey());
            if (orphan != null) {
               ModLog.debug("Discarding planning result {} that nobody collected", entry.getKey());
            }
         }
      }
   }

   public Optional<CraftPlanResult> pollResult(@NotNull UUID taskId) {
      PlanningTask task = this.activeTasks.get(taskId);
      if (task == null) {
         return Optional.empty();
      }

      if (!task.isDone()) {
         return Optional.empty();
      }

      CraftPlanResult result = task.getResult();
      this.activeTasks.remove(taskId);
      this.completedAtMillis.remove(taskId);
      return Optional.of(result);
   }

   public boolean cancelTask(@NotNull UUID taskId) {
      PlanningTask task = this.activeTasks.remove(taskId);
      this.completedAtMillis.remove(taskId);
      if (task != null) {
         task.cancel();
         ModLog.debug("Cancelled planning task {}", taskId);
         return true;
      } else {
         return false;
      }
   }

   public void shutdown() {
      if (!this.shutdown) {
         this.shutdown = true;
         this.activeTasks.values().forEach(PlanningTask::cancel);
         this.activeTasks.clear();
         this.completedAtMillis.clear();
         this.executor.shutdown();

         try {
            if (!this.executor.awaitTermination(5L, TimeUnit.SECONDS)) {
               this.executor.shutdownNow();
            }
         } catch (InterruptedException e) {
            this.executor.shutdownNow();
            Thread.currentThread().interrupt();
         }

         ModLog.info("PlanningTaskManager shutdown complete");
      }
   }
}
