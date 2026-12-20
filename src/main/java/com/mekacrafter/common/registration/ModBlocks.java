package com.mekacrafter.common.registration;

import com.mekacrafter.common.content.block.MekaCrafterBlock;
import com.mekacrafter.common.content.blocktype.MekaCrafterBlockTypes;
import mekanism.common.item.block.MekanismBlockItem;
import mekanism.common.registration.impl.BlockDeferredRegister;
import mekanism.common.registration.impl.BlockRegistryObject;
import net.neoforged.bus.api.IEventBus;

public final class ModBlocks {
   private static final BlockDeferredRegister BLOCKS = new BlockDeferredRegister("mekacrafter");
   public static final BlockRegistryObject<MekaCrafterBlock, MekanismBlockItem> MEKACRAFTER = BLOCKS.register(
      "mekacrafter",
      properties -> new MekaCrafterBlock(MekaCrafterBlockTypes.MEKACRAFTER, properties),
      (block, properties) -> new MekanismBlockItem(block, properties.stacksTo(1))
   );

   private ModBlocks() {
   }

   public static void register(IEventBus eventBus) {
      BLOCKS.register(eventBus);
   }
}
