package com.mekacrafter.common.content.tile;

import com.mekacrafter.crafting.job.AutoCraftJob;
import com.mekacrafter.crafting.job.JobState;
import com.mekacrafter.model.ItemIdentity;
import com.mekacrafter.model.StackAmount;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;

final class MachineJobQueue {
   private MachineJobQueue() {
   }

   static List<AutoCraftJob> queuedJobsBefore(List<AutoCraftJob> jobs, @Nullable UUID activeJobId) {
      if (activeJobId != null && !jobs.isEmpty()) {
         List<AutoCraftJob> reservations = new ArrayList<>();

         for (AutoCraftJob job : jobs) {
            if (job.jobId().equals(activeJobId)) {
               break;
            }

            if (!job.state().isTerminal()) {
               reservations.add(job);
            }
         }

         return List.copyOf(reservations);
      } else {
         return List.of();
      }
   }

   static boolean containsNonTerminalRequest(List<AutoCraftJob> jobs, ItemIdentity target, long amount) {
      for (AutoCraftJob job : jobs) {
         if (!job.state().isTerminal() && job.targetItem().equals(target) && job.requestedAmount() == amount) {
            return true;
         }
      }

      return false;
   }

   static List<StackAmount> collectVisibleMissingStacks(List<AutoCraftJob> jobs) {
      List<StackAmount> all = new ArrayList<>();

      for (AutoCraftJob job : jobs) {
         all.addAll(job.missingStacks());
      }

      return consolidateMissing(all);
   }

   static List<StackAmount> consolidateMissing(List<StackAmount> missing) {
      Map<String, StackAmount> consolidated = new LinkedHashMap<>();

      for (StackAmount stack : missing) {
         consolidated.merge(
            stack.dedupeKey(), stack, (existing, added) -> existing.withAmount(existing.amount() + added.amount()).mergeNeededFor(added.neededFor())
         );
      }

      return List.copyOf(consolidated.values());
   }

   static long totalOutstandingForTarget(List<AutoCraftJob> jobs, UUID rootJobId, ItemIdentity target, @Nullable UUID excludedJobId) {
      long total = 0L;

      for (AutoCraftJob job : jobs) {
         if (!job.state().isTerminal()
            && (excludedJobId == null || !job.jobId().equals(excludedJobId))
            && job.rootJobId().equals(rootJobId)
            && job.targetItem().equals(target)) {
            total += job.requestedAmount();
         }
      }

      return total;
   }

   static boolean hasEarlierNonTerminalInRoot(List<AutoCraftJob> jobs, UUID rootJobId, UUID jobId) {
      for (AutoCraftJob job : jobs) {
         if (job.jobId().equals(jobId)) {
            return false;
         }

         if (!job.state().isTerminal() && job.rootJobId().equals(rootJobId)) {
            return true;
         }
      }

      return false;
   }

   static boolean hasEarlierPreflightWorkInRoot(List<AutoCraftJob> jobs, UUID rootJobId, UUID jobId) {
      for (AutoCraftJob job : jobs) {
         if (job.jobId().equals(jobId)) {
            return false;
         }

         if (job.rootJobId().equals(rootJobId) && (job.state() == JobState.QUEUED || job.state() == JobState.BLOCKED || job.state() == JobState.RUNNING)) {
            return true;
         }
      }

      return false;
   }

   static boolean promoteReadyBlockedJobs(List<AutoCraftJob> jobs, long gameTime, String waitingDetailMessage, String queuedDetailMessage) {
      boolean changed = false;

      for (AutoCraftJob job : jobs) {
         if (job.state() == JobState.BLOCKED
            && waitingDetailMessage.equals(job.detailMessage())
            && firstEarlierTerminalFailureInRoot(jobs, job.rootJobId(), job.jobId()) == null
            && !hasEarlierPreflightWorkInRoot(jobs, job.rootJobId(), job.jobId())) {
            job.updateState(JobState.QUEUED, gameTime, queuedDetailMessage, List.of());
            changed = true;
         }
      }

      return changed;
   }

   @Nullable
   static AutoCraftJob firstEarlierTerminalFailureInRoot(List<AutoCraftJob> jobs, UUID rootJobId, UUID jobId) {
      for (AutoCraftJob job : jobs) {
         if (job.jobId().equals(jobId)) {
            return null;
         }

         if (job.rootJobId().equals(rootJobId) && job.state().isTerminal() && (job.state() == JobState.FAILED || job.state() == JobState.CANCELLED)) {
            return job;
         }
      }

      return null;
   }

   @Nullable
   static AutoCraftJob primaryJobForRoot(List<AutoCraftJob> jobs, UUID rootJobId) {
      AutoCraftJob fallback = null;

      for (AutoCraftJob job : jobs) {
         if (job.rootJobId().equals(rootJobId)) {
            if (!job.intermediateJob()) {
               return job;
            }

            if (fallback == null) {
               fallback = job;
            }
         }
      }

      return fallback;
   }

   static boolean insertBeforeActive(List<AutoCraftJob> jobs, @Nullable UUID activeJobId, AutoCraftJob insertedJob) {
      if (activeJobId == null) {
         return false;
      }

      for (int i = 0; i < jobs.size(); i++) {
         if (jobs.get(i).jobId().equals(activeJobId)) {
            jobs.add(i, insertedJob);
            return true;
         }
      }

      return false;
   }
}
