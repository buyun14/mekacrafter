package com.mekacrafter.crafting.simulation;

import com.mekacrafter.model.ItemIdentity;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Map.Entry;
import mekanism.common.content.qio.QIOFrequency;

public final class QioInventorySnapshot {
   private final Map<ItemIdentity, Long> baseCounts;
   private final Map<ItemIdentity, Long> deltas;
   private long totalCount;
   private int presentTypeCount;
   private final long totalCountCapacity;
   private final int totalTypeCapacity;

   private QioInventorySnapshot(
      Map<ItemIdentity, Long> baseCounts, Map<ItemIdentity, Long> deltas, long totalCount, int presentTypeCount, long totalCountCapacity, int totalTypeCapacity
   ) {
      this.baseCounts = baseCounts;
      this.deltas = deltas;
      this.totalCount = totalCount;
      this.presentTypeCount = presentTypeCount;
      this.totalCountCapacity = totalCountCapacity;
      this.totalTypeCapacity = totalTypeCapacity;
   }

   public static QioInventorySnapshot ofCounts(Map<ItemIdentity, Long> counts, long totalCountCapacity, int totalTypeCapacity) {
      Map<ItemIdentity, Long> copy = new LinkedHashMap<>(counts);
      long totalCount = copy.values().stream().mapToLong(Long::longValue).sum();
      return new QioInventorySnapshot(copy, new LinkedHashMap<>(), totalCount, copy.size(), totalCountCapacity, totalTypeCapacity);
   }

   public static QioInventorySnapshot fromFrequency(QIOFrequency frequency) {
      Map<ItemIdentity, Long> counts = new LinkedHashMap<>();
      frequency.forAllStoredTypes((stack, amount) -> counts.merge(ItemIdentity.of(stack.toStack()), amount, Long::sum));
      return new QioInventorySnapshot(
         counts,
         new LinkedHashMap<>(),
         frequency.getTotalItemCount(),
         counts.size(),
         frequency.getTotalItemCountCapacity(),
         frequency.getTotalItemTypeCapacity()
      );
   }

   public QioInventorySnapshot copy() {
      return new QioInventorySnapshot(
         this.baseCounts, new LinkedHashMap<>(this.deltas), this.totalCount, this.presentTypeCount, this.totalCountCapacity, this.totalTypeCapacity
      );
   }

   public long get(ItemIdentity identity) {
      long base = this.baseCounts.getOrDefault(identity, 0L);
      long delta = this.deltas.getOrDefault(identity, 0L);
      return Math.max(0L, base + delta);
   }

   public Map<ItemIdentity, Long> counts() {
      Map<ItemIdentity, Long> resolved = new LinkedHashMap<>();

      for (Entry<ItemIdentity, Long> entry : this.baseCounts.entrySet()) {
         long value = this.get(entry.getKey());
         if (value > 0L) {
            resolved.put(entry.getKey(), value);
         }
      }

      for (Entry<ItemIdentity, Long> entry : this.deltas.entrySet()) {
         if (entry.getValue() != 0L && !resolved.containsKey(entry.getKey()) && !this.baseCounts.containsKey(entry.getKey())) {
            long value = this.get(entry.getKey());
            if (value > 0L) {
               resolved.put(entry.getKey(), value);
            }
         }
      }

      return resolved;
   }

   public long consume(ItemIdentity identity, long amount) {
      if (amount <= 0L) {
         return 0L;
      }

      long stored = this.get(identity);
      long removed = Math.min(stored, amount);
      if (removed > 0L) {
         long left = stored - removed;
         this.updateDelta(identity, -removed);
         this.totalCount -= removed;
         if (left == 0L) {
            this.presentTypeCount--;
         }
      }

      return removed;
   }

   public boolean canInsert(ItemIdentity identity, long amount) {
      if (amount <= 0L) {
         return true;
      }

      boolean alreadyPresent = this.get(identity) > 0L;
      return !alreadyPresent && this.presentTypeCount >= this.totalTypeCapacity ? false : this.totalCount + amount <= this.totalCountCapacity;
   }

   public boolean insert(ItemIdentity identity, long amount) {
      if (!this.canInsert(identity, amount)) {
         return false;
      }

      if (this.get(identity) == 0L) {
         this.presentTypeCount++;
      }

      this.updateDelta(identity, amount);
      this.totalCount += amount;
      return true;
   }

   private void updateDelta(ItemIdentity identity, long amount) {
      if (amount != 0L) {
         long updated = this.deltas.getOrDefault(identity, 0L) + amount;
         if (updated == 0L) {
            this.deltas.remove(identity);
         } else {
            this.deltas.put(identity, updated);
         }
      }
   }
}
