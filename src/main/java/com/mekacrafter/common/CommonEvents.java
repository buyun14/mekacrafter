package com.mekacrafter.common;

import com.mekacrafter.common.registration.ModBlocks;
import net.minecraft.world.item.CreativeModeTabs;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;

public final class CommonEvents {
   public static void onBuildCreativeTabContents(BuildCreativeModeTabContentsEvent event) {
      if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) {
         event.accept(ModBlocks.MEKACRAFTER.asItem());
      }
   }
}
