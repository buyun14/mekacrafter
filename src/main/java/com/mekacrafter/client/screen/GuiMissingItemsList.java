package com.mekacrafter.client.screen;

import com.mekacrafter.compat.mekanism.client.CraftableItemCatalog;
import com.mekacrafter.model.StackAmount;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Supplier;
import mekanism.client.gui.IGuiWrapper;
import mekanism.client.gui.element.GuiInnerScreen;
import mekanism.client.gui.element.scroll.GuiScrollList;
import mekanism.client.render.IFancyFontRenderer.TextAlignment;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.Item.TooltipContext;
import org.jetbrains.annotations.NotNull;

public class GuiMissingItemsList extends GuiScrollList {
   private static final int ROW_HEIGHT = 18;
   private static final int ICON_PADDING = 2;
   private static final int TEXT_X = 22;
   private final Supplier<List<StackAmount>> source;
   private List<StackAmount> lastSource = List.of();
   private List<StackAmount> sorted = List.of();

   public GuiMissingItemsList(IGuiWrapper gui, int x, int y, int width, int height, Supplier<List<StackAmount>> source) {
      super(gui, x, y, width, height, 18, GuiInnerScreen.SCREEN);
      this.source = source;
      this.refresh();
   }

   private void refresh() {
      List<StackAmount> current = this.source.get();
      if (current == null) {
         current = List.of();
      }

      if (current != this.lastSource) {
         this.lastSource = current;
         this.sorted = current.stream()
            .sorted(Comparator.comparingLong(StackAmount::amount).reversed().thenComparing(StackAmount::displayNameOrFallback))
            .toList();
         if (!this.needsScrollBars()) {
            this.scroll = 0.0;
         }
      }
   }

   public List<StackAmount> entries() {
      this.refresh();
      return this.sorted;
   }

   protected int getMaxElements() {
      this.refresh();
      return this.sorted.size();
   }

   public boolean hasSelection() {
      return false;
   }

   protected void setSelected(int index) {
   }

   public void clearSelection() {
   }

   protected void renderElements(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTicks) {
   }

   public void renderForeground(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTicks) {
      super.renderForeground(guiGraphics, mouseX, mouseY, partialTicks);
      List<StackAmount> entries = this.entries();
      if (!entries.isEmpty()) {
         int scrollIndex = this.getCurrentSelection();
         int focused = this.getFocusedElements();
         int textWidth = this.barXShift - 22 - 2;

         for (int i = 0; i < focused; i++) {
            int index = scrollIndex + i;
            if (index >= entries.size()) {
               break;
            }

            StackAmount entry = entries.get(index);
            int rowY = 1 + 18 * i;
            ItemStack stack = entry.stack().toStack(1);
            this.gui().renderItem(guiGraphics, stack, this.relativeX + 2 + 1, this.relativeY + rowY + 1, 1F);
            Component amount = Component.literal("x" + entry.amount());
            int amountWidth = (int)Math.ceil(this.font().width(amount) * 0.8F) + 2;
            this.drawScaledScrollingString(
               guiGraphics,
               Component.literal(entry.displayNameOrFallback()),
               22,
               rowY + 5,
               TextAlignment.LEFT,
               this.screenTextColor(),
               textWidth - amountWidth,
               0,
               false,
               0.8F
            );
            this.drawScaledScrollingString(
               guiGraphics, amount, 22 + textWidth - amountWidth, rowY + 5, TextAlignment.RIGHT, this.screenTextColor(), amountWidth, 0, false, 0.8F
            );
         }
      }
   }

   public void renderToolTip(@NotNull GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY) {
      super.renderToolTip(guiGraphics, mouseX, mouseY);
      StackAmount hovered = this.hoveredEntry(mouseX, mouseY);
      if (hovered != null) {
         ItemStack stack = hovered.stack().toStack(1);
         if (!stack.isEmpty()) {
            Minecraft minecraft = Minecraft.getInstance();
            List<Component> lines = new ArrayList<>(
               stack.getTooltipLines(
                  TooltipContext.of(minecraft.level), minecraft.player, minecraft.options.advancedItemTooltips ? TooltipFlag.ADVANCED : TooltipFlag.NORMAL
               )
            );
            lines.add(Component.translatable("mekacrafter.missing.amount", new Object[]{hovered.amount()}).withStyle(ChatFormatting.GRAY));
            if (!hovered.neededFor().isEmpty()) {
               MutableComponent consumers = Component.empty();

               for (int i = 0; i < hovered.neededFor().size(); i++) {
                  if (i > 0) {
                     consumers.append(", ");
                  }

                  consumers.append(hovered.neededFor().get(i).toStack(1).getHoverName());
               }

               lines.add(
                  Component.translatable("mekacrafter.missing.needed_for", new Object[]{consumers.withStyle(ChatFormatting.AQUA)})
                     .withStyle(ChatFormatting.GRAY)
               );
            }

            String hintKey = CraftableItemCatalog.isCraftable(hovered.stack()) ? "mekacrafter.missing.base_material" : "mekacrafter.missing.not_craftable";
            lines.add(Component.translatable(hintKey).withStyle(ChatFormatting.YELLOW));
            guiGraphics.setTooltipForNextFrame(this.font(), lines, java.util.Optional.empty(), mouseX, mouseY);
         }
      }
   }

   private StackAmount hoveredEntry(double mouseX, double mouseY) {
      if (!(mouseX < this.getX() + 1) && !(mouseX >= this.getX() + this.barXShift - 1) && !(mouseY < this.getY() + 1) && !(mouseY >= this.getBottom() - 1)) {
         List<StackAmount> entries = this.entries();
         int row = (int)((mouseY - this.getY() - 1.0) / 18.0);
         if (row >= 0 && row < this.getFocusedElements()) {
            int index = this.getCurrentSelection() + row;
            return index < entries.size() ? entries.get(index) : null;
         } else {
            return null;
         }
      } else {
         return null;
      }
   }
}
