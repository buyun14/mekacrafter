package com.mekacrafter.compat.mekanism.qio;

import com.mekacrafter.model.FrequencyTarget;
import java.util.Optional;
import mekanism.common.component.FrequencyAware;
import mekanism.common.content.qio.QIOFrequency;
import mekanism.common.lib.frequency.FrequencyTypes;
import mekanism.common.lib.frequency.IFrequencyItem;
import mekanism.common.registries.MekanismDataComponents;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

public final class MekanismQioContextResolver {
   private MekanismQioContextResolver() {
   }

   public static boolean isQioFrequencyItem(ItemStack stack) {
      return !stack.isEmpty() && stack.getItem() instanceof IFrequencyItem frequencyItem && frequencyItem.getFrequencyType() == FrequencyTypes.QIO;
   }

   public static Optional<QioMenuContext> resolvePortableDashboardContext(ItemStack stack) {
      QIOFrequency frequency = getItemFrequency(stack);
      return frequency == null ? Optional.empty() : Optional.of(new QioMenuContext(FrequencyTarget.of(frequency)));
   }

   @Nullable
   public static QIOFrequency getItemFrequency(ItemStack stack) {
      if (!isQioFrequencyItem(stack)) {
         return null;
      }

      DataComponentType<FrequencyAware<QIOFrequency>> componentType = (DataComponentType<FrequencyAware<QIOFrequency>>)MekanismDataComponents.QIO_FREQUENCY
         .get();
      FrequencyAware<QIOFrequency> frequencyAware = (FrequencyAware<QIOFrequency>)stack.get(componentType);
      if (frequencyAware == null) {
         return null;
      }

      return frequencyAware.identity().map(id -> FrequencyTypes.QIO.getFrequency(id.ownerUUID(), id.securityMode(), id.key())).orElse(null);
   }

   public static Optional<QioFrequencyBridge> resolveFrequency(MinecraftServer server, FrequencyTarget target) {
      if (!target.isPublic() && target.owner() == null) return Optional.empty();
      QIOFrequency frequency = FrequencyTypes.QIO.getFrequency(target.owner(), target.security(), target.name());
      return frequency == null ? Optional.empty() : Optional.of(new QioFrequencyBridge(target, frequency));
   }
}
