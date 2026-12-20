package com.mekacrafter.common.event;

import com.mekacrafter.crafting.planning.PlanningTaskManagerRegistry;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

@EventBusSubscriber(modid = "mekacrafter")
public class ServerLifecycleEvents {
   @SubscribeEvent
   public static void onServerStopping(ServerStoppingEvent event) {
      PlanningTaskManagerRegistry.getInstance().shutdown();
      com.mekacrafter.terminal.Terminal.clear();
   }
}
