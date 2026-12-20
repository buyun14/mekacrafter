package com.mekacrafter.client;

import com.mekacrafter.crafting.job.JobState;
import com.mekacrafter.model.StackAmount;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

public final class ClientNotifications {
   private ClientNotifications() {
   }

   public static void showJobFinishedToast(ItemStack target, long amount, JobState state, String detailMessageKey, List<StackAmount> missing) {
      if (state == JobState.COMPLETED || state == JobState.FAILED || state == JobState.BLOCKED || state == JobState.CANCELLED) {
         Minecraft minecraft = Minecraft.getInstance();
         if (minecraft.gui.toastManager() != null) {
            Component title = Component.translatable(titleKey(state));
            List<FormattedCharSequence> body = buildBody(minecraft, target, amount, detailMessageKey, missing);
            minecraft.gui.toastManager().addToast(new MachineJobToast(title, body, MachineJobToast.durationFor(state), MachineJobToast.soundFor(state)));
         }
      }
   }

   private static List<FormattedCharSequence> buildBody(Minecraft minecraft, ItemStack target, long amount, String detailMessageKey, List<StackAmount> missing) {
      List<Component> rawLines = new ArrayList<>();
      rawLines.add(Component.literal(target.getHoverName().getString() + " x" + amount));
      if (detailMessageKey != null && !detailMessageKey.isBlank()) {
         rawLines.add(Component.translatable(detailMessageKey));
      }

      if (missing != null && !missing.isEmpty()) {
         StackAmount firstMissing = missing.get(0);
         rawLines.add(Component.translatable("mekacrafter.toast.missing_material", new Object[]{firstMissing.displayNameOrFallback(), firstMissing.amount()}));
      }

      List<FormattedCharSequence> wrapped = new ArrayList<>();

      for (Component line : rawLines) {
         wrapped.addAll(minecraft.font.split(line, 206));
      }

      return wrapped;
   }

   private static String titleKey(JobState state) {
      return switch (state) {
         case COMPLETED -> "mekacrafter.toast.job_completed";
         case BLOCKED -> "mekacrafter.toast.job_blocked";
         case FAILED -> "mekacrafter.toast.job_failed";
         case CANCELLED -> "mekacrafter.toast.job_cancelled";
         default -> "mekacrafter.toast.job_update";
      };
   }
}
