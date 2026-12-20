package com.mekacrafter.common.inventory;

import com.mekacrafter.common.content.tile.MekaCrafterBlockEntity;
import com.mekacrafter.common.content.tile.MekaCrafterMachineState;
import com.mekacrafter.common.registration.ModMenus;
import net.minecraft.world.entity.player.Player;
import mekanism.common.inventory.container.tile.MekanismTileContainer;
import net.minecraft.world.entity.player.Inventory;
import org.jetbrains.annotations.NotNull;

public class MekaCrafterMenu extends MekanismTileContainer<MekaCrafterBlockEntity> {
   public MekaCrafterMenu(int id, Inventory inventory, MekaCrafterBlockEntity tile) {
      super(ModMenus.MEKACRAFTER, id, inventory, tile);
   }

   public static MekaCrafterBlockEntity accessibleTile(Player player, net.minecraft.core.BlockPos pos) {
      if (player.containerMenu instanceof MekaCrafterMenu menu && menu.tile.getBlockPos().equals(pos) && menu.stillValid(player)) {
         return menu.tile;
      }
      return null;
   }

   @Override
   public boolean stillValid(Player player) {
      return super.stillValid(player) && (player.level().isClientSide() || (player.level() == tile.getLevel()
         && player.isWithinBlockInteractionRange(tile.getBlockPos(), 4) && tile.canAccessFrequency(player)));
   }

   @Override
   protected void addInventorySlots(@NotNull Inventory inv) {
   }

   public MekaCrafterMachineState machineState() {
      return tile.getMachineState();
   }

   public int energyUpgrades() {
      return tile.energyUpgrades();
   }
}
