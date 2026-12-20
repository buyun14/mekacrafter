package com.mekacrafter.common.registration;

import com.mekacrafter.common.content.tile.MekaCrafterBlockEntity;
import com.mekacrafter.common.inventory.MekaCrafterMenu;
import mekanism.common.registration.impl.ContainerTypeDeferredRegister;
import mekanism.common.registration.impl.ContainerTypeRegistryObject;
import net.neoforged.bus.api.IEventBus;

public final class ModMenus {
   private static final ContainerTypeDeferredRegister MENUS = new ContainerTypeDeferredRegister("mekacrafter");
   public static final ContainerTypeRegistryObject<MekaCrafterMenu> MEKACRAFTER = MENUS.register(
      "mekacrafter", MekaCrafterBlockEntity.class, MekaCrafterMenu::new
   );

   private ModMenus() {
   }

   public static void register(IEventBus eventBus) {
      MENUS.register(eventBus);
   }
}
