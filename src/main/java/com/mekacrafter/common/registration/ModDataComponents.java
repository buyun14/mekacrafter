package com.mekacrafter.common.registration;

import com.mekacrafter.model.FrequencyTarget;
import com.mekacrafter.model.StackAmount;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.DeferredRegister.DataComponents;

public final class ModDataComponents {
   private static final DataComponents DATA_COMPONENTS = DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, "mekacrafter");
   public static final DeferredHolder<DataComponentType<?>, DataComponentType<FrequencyTarget>> BOUND_FREQUENCY = DATA_COMPONENTS.registerComponentType(
      "bound_frequency", builder -> builder.persistent(FrequencyTarget.CODEC).networkSynchronized(FrequencyTarget.STREAM_CODEC)
   );
   public static final DeferredHolder<DataComponentType<?>, DataComponentType<List<StackAmount>>> RESERVED_INPUTS = DATA_COMPONENTS.registerComponentType(
      "reserved_inputs", builder -> builder.persistent(StackAmount.CODEC.listOf()).networkSynchronized(StackAmount.STREAM_CODEC.apply(ByteBufCodecs.list()))
   );
   public static final DeferredHolder<DataComponentType<?>, DataComponentType<UUID>> LAST_CONFIGURATOR = DATA_COMPONENTS.registerComponentType(
      "last_configurator", builder -> builder.persistent(UUIDUtil.CODEC).networkSynchronized(UUIDUtil.STREAM_CODEC)
   );

   private ModDataComponents() {
   }

   public static void register(IEventBus eventBus) {
      DATA_COMPONENTS.register(eventBus);
   }
}
