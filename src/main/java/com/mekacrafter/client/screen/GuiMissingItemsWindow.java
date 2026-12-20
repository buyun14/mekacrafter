package com.mekacrafter.client.screen;

import com.mekacrafter.model.StackAmount;
import java.util.List;
import java.util.function.Supplier;
import mekanism.api.text.ILangEntry;
import mekanism.client.gui.IGuiWrapper;
import mekanism.client.gui.element.button.GuiPinButton;
import mekanism.client.gui.element.button.TranslationButton;
import mekanism.client.gui.element.window.GuiWindow;
import mekanism.client.gui.element.window.GuiWindow.InteractionStrategy;
import mekanism.client.render.IFancyFontRenderer.TextAlignment;
import mekanism.common.inventory.container.SelectedWindowData.WindowType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

public class GuiMissingItemsWindow extends GuiWindow {
   public static final int WIDTH = 200;
   public static final int HEIGHT = 164;
   private static final int LIST_HEIGHT = 104;
   private static final ILangEntry TITLE = () -> "mekacrafter.missing.title";
   private static final ILangEntry CLEAR = () -> "mekacrafter.missing.clear";
   private static final ILangEntry CLEAR_TOOLTIP = () -> "mekacrafter.missing.clear_tooltip";
   private static final ILangEntry HINT = () -> "mekacrafter.missing.hint";
   private final GuiMissingItemsList list;
   private final TranslationButton clearButton;
   private final boolean initialized;

   public GuiMissingItemsWindow(IGuiWrapper gui, int x, int y, Supplier<List<StackAmount>> missing, Runnable clearAction) {
      super(gui, x, y, 200, 164, WindowType.UNSPECIFIED);
      this.interactionStrategy = InteractionStrategy.ALL;
      if (MissingWindowPrefs.pinned()) {
         super.togglePinned();
      }

      this.addChild(new GuiPinButton(gui, this.relativeX + 16, this.relativeY + 6, this));
      this.list = (GuiMissingItemsList)this.addChild(new GuiMissingItemsList(gui, this.relativeX + 6, this.relativeY + 18, 188, 104, missing));
      this.clearButton = (TranslationButton)this.addChild(
         new TranslationButton(gui, this.relativeX + 200 - 66, this.relativeY + 164 - 26, 60, 14, CLEAR, (element, mouseX, mouseY) -> {
            clearAction.run();
            return true;
         })
      );
      this.clearButton.setTooltip(CLEAR_TOOLTIP);
      this.initialized = true;
   }

   public static int openX(IGuiWrapper gui, int defaultX) {
      int saved = MissingWindowPrefs.x();
      if (saved == Integer.MAX_VALUE) {
         return defaultX;
      }

      int screenWidth = Minecraft.getInstance().getWindow().getGuiScaledWidth();
      return Math.max(-gui.getLeftPos(), Math.min(saved, screenWidth - gui.getLeftPos() - 200));
   }

   public static int openY(IGuiWrapper gui, int defaultY) {
      int saved = MissingWindowPrefs.y();
      if (saved == Integer.MAX_VALUE) {
         return defaultY;
      }

      int screenHeight = Minecraft.getInstance().getWindow().getGuiScaledHeight();
      return Math.max(-gui.getTopPos(), Math.min(saved, screenHeight - gui.getTopPos() - 164));
   }

   protected int getTitlePadStart() {
      return 30;
   }

   public void togglePinned() {
      super.togglePinned();
      if (this.initialized) {
         MissingWindowPrefs.update(this.relativeX, this.relativeY, this.isPinned());
      }
   }

   public void close() {
      super.close();
      MissingWindowPrefs.update(this.relativeX, this.relativeY, this.isPinned());
   }

   public void renderForeground(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTicks) {
      super.renderForeground(guiGraphics, mouseX, mouseY, partialTicks);
      this.drawTitleText(guiGraphics, TITLE.translate(), 5);
      List<StackAmount> entries = this.list.entries();
      this.clearButton.active = !entries.isEmpty();
      Component summary;
      if (entries.isEmpty()) {
         summary = Component.translatable("mekacrafter.missing.empty");
      } else {
         long total = 0L;

         for (StackAmount entry : entries) {
            total += entry.amount();
         }

         summary = Component.translatable("mekacrafter.missing.summary", new Object[]{entries.size(), total});
      }

      int textY = 126;
      this.drawScaledScrollingString(guiGraphics, HINT.translate(), 6, textY, TextAlignment.LEFT, this.titleTextColor(), 188, 0, false, 0.7F);
      this.drawScaledScrollingString(guiGraphics, summary, 6, 141, TextAlignment.LEFT, this.titleTextColor(), 124, 0, false, 0.8F);
   }
}
