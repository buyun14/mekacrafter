package com.mekacrafter.crafting.execution;

import com.mekacrafter.compat.mekanism.qio.QioFrequencyBridge;
import com.mekacrafter.crafting.recipe.CraftPlan;
import com.mekacrafter.model.ItemIdentity;
import com.mekacrafter.model.StackAmount;
import com.mekacrafter.util.LangKeys;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.neoforged.neoforge.transfer.transaction.Transaction;

public final class ReservedInputBuffer {
   private ReservedInputBuffer() {}

   // Each phase is atomic, including partial insertions into a nearly full drive.
   public static ReserveResult reserveInputs(CraftPlan plan, QioFrequencyBridge bridge) {
      Map<ItemIdentity, Long> reserved = new LinkedHashMap<>();
      List<StackAmount> missing = new ArrayList<>();
      try (Transaction tx = Transaction.openRoot()) {
         for (StackAmount delta : plan.netDeltas()) {
            if (delta.amount() >= 0) continue;
            long required = Math.negateExact(delta.amount());
            long taken = bridge.extract(delta.stack(), required, tx);
            if (taken != required) missing.add(new StackAmount(delta.stack(), required - taken));
            reserved.merge(delta.stack(), taken, Math::addExact);
         }
         if (!missing.isEmpty()) return new ReserveResult(false, LangKeys.MISSING_MATERIALS, List.copyOf(missing), Map.of());
         tx.commit();
         return new ReserveResult(true, "", List.of(), Map.copyOf(reserved));
      }
   }

   public static boolean release(QioFrequencyBridge bridge, Map<ItemIdentity, Long> reserved) {
      try (Transaction tx = Transaction.openRoot()) {
         for (var entry : reserved.entrySet()) {
            long amount = entry.getValue();
            if (bridge.insert(entry.getKey(), amount, tx) != amount) return false;
         }
         tx.commit();
         return true;
      }
   }

   public static CommitResult commitOutputs(CraftPlan plan, QioFrequencyBridge bridge) {
      try (Transaction tx = Transaction.openRoot()) {
         for (StackAmount delta : plan.netDeltas()) {
            if (delta.amount() > 0 && bridge.insert(delta.stack(), delta.amount(), tx) != delta.amount()) {
               return new CommitResult(false, LangKeys.EXECUTION_FAILED, List.of());
            }
         }
         tx.commit();
         return new CommitResult(true, "", List.of());
      }
   }

   public record CommitResult(boolean success, String messageKey, List<StackAmount> missing) {}
   public record ReserveResult(boolean success, String messageKey, List<StackAmount> missing, Map<ItemIdentity, Long> reserved) {}
}
