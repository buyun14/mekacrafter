package com.mekacrafter.client;

import com.mekacrafter.crafting.job.AutoCraftJob;
import com.mekacrafter.model.StackAmount;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;

public final class MachineClientState {
   private static final Map<BlockPos, MachineClientState.Snapshot> SNAPSHOTS = new LinkedHashMap<>();

   private MachineClientState() {
   }

   public static void put(MachineClientState.Snapshot snapshot) {
      SNAPSHOTS.put(snapshot.pos(), snapshot);
   }

   public static MachineClientState.Snapshot get(BlockPos pos) {
      return SNAPSHOTS.get(pos);
   }

   public static void clear() {
      SNAPSHOTS.clear();
   }

   public record Snapshot(
      BlockPos pos,
      List<AutoCraftJob> jobs,
      String statusKey,
      String frequencyName,
      ItemStack currentRecipe,
      int currentRecipeIndex,
      int currentRecipeTotal,
      int recipeProgress,
      int recipeProgressTotal,
      int overallProgress,
      int overallProgressTotal,
      List<StackAmount> missing
   ) {
   }
}
