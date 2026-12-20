package com.mekacrafter.compat.mekanism.qio;

import com.mekacrafter.crafting.simulation.QioInventorySnapshot;
import com.mekacrafter.model.FrequencyTarget;
import com.mekacrafter.model.ItemIdentity;
import mekanism.common.content.qio.QIOFrequency;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.transaction.TransactionContext;

public record QioFrequencyBridge(FrequencyTarget target, QIOFrequency frequency) {
   public QioInventorySnapshot createSnapshot() {
      return QioInventorySnapshot.fromFrequency(frequency);
   }

   public long extract(ItemIdentity item, long amount, TransactionContext tx) {
      return frequency.massExtract(ItemResource.of(item.item(), item.components()), amount, tx);
   }

   public long insert(ItemIdentity item, long amount, TransactionContext tx) {
      return frequency.massInsert(ItemResource.of(item.item(), item.components()), amount, tx);
   }
}
