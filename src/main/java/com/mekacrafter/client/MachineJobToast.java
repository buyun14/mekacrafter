package com.mekacrafter.client;

import com.mekacrafter.crafting.job.JobState;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastManager;
import net.minecraft.client.gui.components.toasts.Toast.Visibility;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;

final class MachineJobToast implements Toast {
   private static final Identifier BACKGROUND_SPRITE = Identifier.withDefaultNamespace("toast/advancement");
   private static final int DEFAULT_WIDTH = 240;
   private final Component title;
   private final List<FormattedCharSequence> bodyLines;
   private final int width;
   private final int displayTimeMs;
   private final SoundEvent soundEvent;
   private Visibility visibility = Visibility.SHOW;

   MachineJobToast(Component title, List<FormattedCharSequence> bodyLines, int displayTimeMs, SoundEvent soundEvent) {
      this.title = title;
      this.bodyLines = bodyLines;
      this.width = 240;
      this.displayTimeMs = displayTimeMs;
      this.soundEvent = soundEvent;
   }

   public Visibility getWantedVisibility() { return visibility; }

   public SoundEvent getSoundEvent() { return soundEvent; }

   public void update(ToastManager manager, long elapsed) {
      visibility = elapsed < displayTimeMs * manager.getNotificationDisplayTimeMultiplier() ? Visibility.SHOW : Visibility.HIDE;
   }

   public void extractRenderState(GuiGraphicsExtractor guiGraphics, Font font, long elapsed) {
      guiGraphics.blitSprite(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, BACKGROUND_SPRITE, 0, 0, width, height());
      guiGraphics.text(font, this.title, 18, 7, 0xffffff00, false);

      for (int i = 0; i < this.bodyLines.size(); i++) {
         guiGraphics.text(font, this.bodyLines.get(i), 18, 18 + i * 12, 0xffffffff, false);
      }


   }

   public int width() {
      return this.width;
   }

   public int height() {
      return 20 + Math.max(this.bodyLines.size(), 1) * 12;
   }

   static int durationFor(JobState state) {
      return switch (state) {
         case COMPLETED -> 8000;
         case FAILED, BLOCKED -> 12000;
         case CANCELLED -> 7000;
         default -> 6000;
      };
   }

   static SoundEvent soundFor(JobState state) {
      return switch (state) {
         case COMPLETED -> SoundEvents.UI_TOAST_CHALLENGE_COMPLETE;
         case FAILED, BLOCKED -> (SoundEvent)SoundEvents.NOTE_BLOCK_BASS.value();
         case CANCELLED -> (SoundEvent)SoundEvents.UI_BUTTON_CLICK.value();
         default -> SoundEvents.UI_TOAST_IN;
      };
   }
}
