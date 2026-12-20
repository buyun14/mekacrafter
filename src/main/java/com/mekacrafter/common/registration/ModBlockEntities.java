package com.mekacrafter.common.registration;

import com.mekacrafter.common.content.tile.MekaCrafterBlockEntity;
import mekanism.common.registration.impl.TileEntityTypeDeferredRegister;
import mekanism.common.registration.impl.TileEntityTypeRegistryObject;
import mekanism.common.tile.base.TileEntityMekanism;
import net.neoforged.bus.api.IEventBus;

public final class ModBlockEntities {
   private static final TileEntityTypeDeferredRegister BLOCK_ENTITY_TYPES = new TileEntityTypeDeferredRegister("mekacrafter");
   public static final TileEntityTypeRegistryObject<MekaCrafterBlockEntity> MEKACRAFTER = BLOCK_ENTITY_TYPES.mekBuilder(
         ModBlocks.MEKACRAFTER, MekaCrafterBlockEntity::new
      )
      .clientTicker(TileEntityMekanism::tickClient)
      .serverTicker(TileEntityMekanism::tickServer)
      .build();

   private ModBlockEntities() {
   }

   public static void register(IEventBus eventBus) {
      BLOCK_ENTITY_TYPES.register(eventBus);
   }
}
