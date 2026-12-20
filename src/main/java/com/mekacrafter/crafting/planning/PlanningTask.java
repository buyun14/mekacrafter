package com.mekacrafter.crafting.planning;

import com.mekacrafter.crafting.recipe.CraftPlanResult;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public record PlanningTask(UUID taskId, UUID jobId, CompletableFuture<CraftPlanResult> future) {
   public boolean isDone() {
      return this.future.isDone();
   }

   public CraftPlanResult getResult() {
      if (!this.future.isDone()) {
         return null;
      }

      try {
         return this.future.get();
      } catch (Exception e) {
         return CraftPlanResult.failure("mekacrafter.message.planning_task_exception", List.of());
      }
   }

   public boolean isCancelled() {
      return this.future.isCancelled();
   }

   public void cancel() {
      this.future.cancel(true);
   }
}
