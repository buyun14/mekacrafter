package com.mekacrafter;

import com.mekacrafter.client.ClientBootstrap;
import com.mekacrafter.common.CommonBootstrap;
import com.mekacrafter.common.config.MekaCrafterConfig;
import com.mekacrafter.common.registration.ModBlockEntities;
import com.mekacrafter.common.registration.ModBlocks;
import com.mekacrafter.common.registration.ModDataComponents;
import com.mekacrafter.common.registration.ModMenus;
import com.mekacrafter.network.ModNetwork;
import com.mekacrafter.util.ModLog;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig.Type;
import net.neoforged.fml.loading.FMLEnvironment;

@Mod("mekacrafter")
public final class MekaCrafter {
   public static final String MOD_ID = "mekacrafter";
   public static final String MOD_NAME = "MekaCrafter";
   public static final String MEKANISM_MOD_ID = "mekanism";

   public MekaCrafter(IEventBus modEventBus, ModContainer container) {
      ModLog.info("Bootstrapping {}.", "MekaCrafter");
      container.registerConfig(Type.SYNCED, MekaCrafterConfig.SPEC);
      ModDataComponents.register(modEventBus);
      ModBlocks.register(modEventBus);
      ModBlockEntities.register(modEventBus);
      ModMenus.register(modEventBus);
      ModNetwork.register(modEventBus);
      CommonBootstrap.init(modEventBus);
      if (FMLEnvironment.getDist() == Dist.CLIENT) {
         ClientBootstrap.init(modEventBus);
      }
   }
}
