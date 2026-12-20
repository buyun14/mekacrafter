package com.mekacrafter.client.screen;

import com.mekacrafter.client.MachineClientState;
import com.mekacrafter.common.content.tile.MekaCrafterBlockEntity;
import com.mekacrafter.common.content.tile.MekaCrafterMachineState;
import com.mekacrafter.common.inventory.MekaCrafterMenu;
import com.mekacrafter.compat.mekanism.client.CraftableItemCatalog;
import com.mekacrafter.crafting.job.AutoCraftJob;
import com.mekacrafter.crafting.job.JobState;
import com.mekacrafter.model.ItemIdentity;
import com.mekacrafter.model.StackAmount;
import com.mekacrafter.network.packet.C2SCancelMachineJobPacket;
import com.mekacrafter.network.packet.C2SClearMachineJobsPacket;
import com.mekacrafter.network.packet.C2SClearMachineMissingPacket;
import com.mekacrafter.network.packet.C2SRequestMachineSnapshotPacket;
import com.mekacrafter.network.packet.C2SStartMachineCraftPacket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import mekanism.api.text.ILangEntry;
import mekanism.client.gui.GuiMekanismTile;
import mekanism.client.gui.element.GuiInnerScreen;
import mekanism.client.gui.element.bar.GuiDynamicHorizontalRateBar;
import mekanism.client.gui.element.bar.GuiBar.IBarInfoHandler;
import mekanism.client.gui.element.button.TranslationButton;
import mekanism.client.gui.element.gauge.GaugeType;
import mekanism.client.gui.element.gauge.GuiEnergyGauge;
import mekanism.client.gui.element.scroll.GuiSlotScroll;
import mekanism.client.gui.element.scroll.GuiTextScrollList;
import mekanism.client.gui.element.tab.GuiEnergyTab;
import mekanism.client.gui.element.text.BackgroundType;
import mekanism.client.gui.element.text.GuiTextField;
import mekanism.client.gui.element.text.IconType;
import mekanism.client.gui.element.window.GuiWindow;
import mekanism.client.render.IFancyFontRenderer.TextAlignment;
import mekanism.common.inventory.ISlotClickHandler;
import mekanism.common.inventory.ISlotClickHandler.IScrollableSlot;
import net.neoforged.neoforge.transfer.item.ItemResource;
import mekanism.common.util.text.InputValidator;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;

public class MekaCrafterScreen extends GuiMekanismTile<MekaCrafterBlockEntity, MekaCrafterMenu> implements ISlotClickHandler {
   private static final ILangEntry START = () -> "mekacrafter.gui.start";
   private static final ILangEntry CANCEL = () -> "mekacrafter.gui.cancel";
   private static final ILangEntry CLEAR_DONE = () -> "mekacrafter.gui.clear_done";
   private static final ILangEntry MISSING = () -> "mekacrafter.gui.missing";
   private static final ILangEntry START_TOOLTIP = () -> "mekacrafter.gui.start_tooltip";
   private static final ILangEntry CANCEL_TOOLTIP = () -> "mekacrafter.gui.cancel_tooltip";
   private static final ILangEntry CLEAR_DONE_TOOLTIP = () -> "mekacrafter.gui.clear_done_tooltip";
   private static final ILangEntry MISSING_TOOLTIP = () -> "mekacrafter.gui.missing_tooltip";
   private static final int GUI_WIDTH = 236;
   private static final int GUI_HEIGHT = 276;
   private static final int MARGIN = 8;
   private static final int STATUS_Y = 16;
   private static final int STATUS_WIDTH = 196;
   private static final int STATUS_HEIGHT = 34;
   private static final int ENERGY_GAUGE_X = 210;
   private static final int CONTROLS_LABEL_Y = 54;
   private static final int CONTROLS_Y = 62;
   private static final int SEARCH_WIDTH = 106;
   private static final int AMOUNT_X = 120;
   private static final int AMOUNT_WIDTH = 34;
   private static final int START_X = 160;
   private static final int START_WIDTH = 44;
   private static final int CATALOG_LABEL_Y = 78;
   private static final int CATALOG_Y = 86;
   private static final int CATALOG_COLUMNS = 11;
   private static final int CATALOG_ROWS = 4;
   private static final int DETAILS_Y = 162;
   private static final int DETAILS_WIDTH = 220;
   private static final int DETAILS_HEIGHT = 36;
   private static final int PROGRESS_LABEL_Y = 203;
   private static final int PROGRESS_BAR_X = 60;
   private static final int PROGRESS_WIDTH = 96;
   private static final int PROGRESS_TEXT_X = 162;
   private static final int QUEUE_LABEL_Y = 216;
   private static final int QUEUE_Y = 224;
   private static final int QUEUE_WIDTH = 150;
   private static final int QUEUE_HEIGHT = 44;
   private static final int BUTTON_X = 164;
   private static final int BUTTON_WIDTH = 64;
   private static final int BUTTON_HEIGHT = 14;
   private static final int BUTTON_SPACING = 15;
   private static final int TEXT_PADDING = 10;
   private GuiTextField searchField;
   private GuiTextField amountField;
   private TranslationButton startButton;
   private TranslationButton cancelButton;
   private TranslationButton clearButton;
   private TranslationButton missingButton;
   private GuiTextScrollList queueList;
   private List<MekaCrafterScreen.CraftableSlot> craftables = List.of();
   private List<AutoCraftJob> queueEntries = List.of();
   private ItemIdentity selected;
   private long lastSnapshotRequest;
   private GuiMissingItemsWindow missingWindow;

   public MekaCrafterScreen(MekaCrafterMenu container, Inventory inv, Component title) {
      super(container, inv, title, 236, 276);
      this.dynamicSlots = true;
   }

   protected void addGuiElements() {
      super.addGuiElements();
      this.addRenderableWidget(new GuiInnerScreen(this, 8, 16, 196, 34, this::statusLines).clearFormat().padding(4).spacing(2).textScale(0.8F));
      this.addRenderableWidget(new GuiEnergyGauge(((MekaCrafterBlockEntity)this.tile).getEnergyContainer(), GaugeType.STANDARD, this, 210, 16));
      this.searchField = (GuiTextField)this.addRenderableWidget(new GuiTextField(this, 8, 62, 106, 12));
      this.searchField.setMaxLength(64);
      this.searchField.setBackground(BackgroundType.DIGITAL);
      this.searchField.setIcon(IconType.DIGITAL);
      this.searchField.setResponder(ignored -> this.refreshCraftables());
      this.amountField = (GuiTextField)this.addRenderableWidget(new GuiTextField(this, 120, 62, 34, 12));
      this.amountField.setMaxLength(7);
      this.amountField.setBackground(BackgroundType.DIGITAL);
      this.amountField.setInputValidator(InputValidator.DIGIT);
      this.amountField.setText("1");
      this.amountField.setEnterHandler(field -> this.startCraft());
      this.startButton = (TranslationButton)this.addRenderableWidget(new TranslationButton(this, 160, 61, 44, 14, START, (element, mouseX, mouseY) -> {
         this.startCraft();
         return true;
      }));
      this.startButton.setTooltip(START_TOOLTIP);
      this.startButton.active = false;
      this.addRenderableWidget(new GuiSlotScroll(this, 10, 86, 11, 4, () -> List.copyOf(this.craftables), this));
      this.addRenderableWidget(new GuiInnerScreen(this, 8, 162, 220, 36, this::detailLines).clearFormat().padding(4).spacing(2).textScale(0.8F));
      this.addRenderableWidget(new GuiDynamicHorizontalRateBar(this, new IBarInfoHandler() {
         public Component getTooltip() {
            return MekaCrafterScreen.this.progressTooltip();
         }

         public double getLevel() {
            return MekaCrafterScreen.this.progressLevel();
         }
      }, 60, 202, 96));
      this.queueList = (GuiTextScrollList)this.addRenderableWidget(new GuiTextScrollList(this, 8, 224, 150, 44));
      this.cancelButton = (TranslationButton)this.addRenderableWidget(new TranslationButton(this, 164, 224, 64, 14, CANCEL, (element, mouseX, mouseY) -> {
         this.cancelSelectedJob();
         return true;
      }));
      this.cancelButton.setTooltip(CANCEL_TOOLTIP);
      this.clearButton = (TranslationButton)this.addRenderableWidget(new TranslationButton(this, 164, 239, 64, 14, CLEAR_DONE, (element, mouseX, mouseY) -> {
         net.neoforged.neoforge.client.network.ClientPacketDistributor.sendToServer(new C2SClearMachineJobsPacket(((MekaCrafterBlockEntity)this.tile).getBlockPos()), new CustomPacketPayload[0]);
         return true;
      }));
      this.clearButton.setTooltip(CLEAR_DONE_TOOLTIP);
      this.missingButton = (TranslationButton)this.addRenderableWidget(new TranslationButton(this, 164, 254, 64, 14, MISSING, (element, mouseX, mouseY) -> {
         this.toggleMissingWindow();
         return true;
      }));
      this.missingButton.setTooltip(MISSING_TOOLTIP);
      this.cancelButton.active = false;
      this.clearButton.active = false;
      this.missingButton.active = false;
      this.addRenderableWidget(
         new GuiEnergyTab(this, (mekanism.common.capabilities.energy.MachineEnergyContainer<?>) tile.getEnergyContainer(), () -> ((MekaCrafterBlockEntity)this.tile).visualUsage)
      );
      this.refreshCraftables();
      this.requestSnapshot(true);
      if (this.missingWindow == null && MissingWindowPrefs.pinned()) {
         this.openMissingWindow();
      }
   }

   protected void drawForegroundText(@NotNull GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTicks) {
      this.renderTitleText(guiGraphics);
      this.drawLabel(guiGraphics, "mekacrafter.gui.search", 8, 54);
      this.drawLabel(guiGraphics, "mekacrafter.gui.amount", 120, 54);
      this.drawLabel(guiGraphics, "mekacrafter.gui.craftables", 8, 78);
      this.drawLabel(guiGraphics, "mekacrafter.gui.progress", 8, 203);
      this.drawLabel(guiGraphics, "mekacrafter.gui.queue", 8, 216);
      this.drawScaledScrollingString(guiGraphics, this.progressText(), 162, 204, TextAlignment.LEFT, this.titleTextColor(), 66, 0, false, 0.8F);
      super.drawForegroundText(guiGraphics, mouseX, mouseY, partialTicks);
   }

   private void drawLabel(GuiGraphicsExtractor guiGraphics, String key, int x, int y) {
      guiGraphics.text(this.font, Component.translatable(key), x, y, this.titleTextColor(), false);
   }

   public void containerTick() {
      super.containerTick();
      this.requestSnapshot(false);
      MachineClientState.Snapshot snapshot = this.snapshot();
      List<AutoCraftJob> jobs = snapshot == null ? List.of() : snapshot.jobs();
      this.updateQueue(jobs);
      this.cancelButton.active = this.selectedQueueJob() != null;
      this.clearButton.active = jobs.stream().anyMatch(job -> job.state().isTerminal());
      int missingCount = snapshot == null ? 0 : snapshot.missing().size();
      this.missingButton.active = missingCount > 0 || this.missingWindow != null;
      this.missingButton
         .setMessage(missingCount > 0 ? Component.translatable("mekacrafter.gui.missing_count", new Object[]{missingCount}) : MISSING.translate());
      this.startButton.active = this.selected != null && ((MekaCrafterBlockEntity)this.tile).isFrequencyBoundForGui();
   }

   private void updateQueue(List<AutoCraftJob> jobs) {
      AutoCraftJob selectedJob = selectedQueueJob();
      this.queueEntries = jobs;
      if (selectedJob != null && (selectedQueueJob() == null || !selectedJob.jobId().equals(selectedQueueJob().jobId()))) {
         queueList.clearSelection();
      }
      List<String> lines = new ArrayList<>(jobs.size());

      for (AutoCraftJob job : jobs) {
         Component name = job.targetItem().toStack(1).getHoverName();
         String tag = Component.translatable(stateTagKey(job)).getString();
         String progress = "";
         if (job.state() == JobState.RUNNING && job.hasProgress()) {
            progress = " " + percent(job.progressUnits(), job.progressTotalUnits()) + "%";
         }

         String prefix = job.intermediateJob() ? "  " : "";
         lines.add(prefix + tag + " " + name.getString() + " x" + job.requestedAmount() + progress);
      }

      this.queueList.setText(lines);
   }

   private static String stateTagKey(AutoCraftJob job) {
      return switch (job.state()) {
         case QUEUED -> "mekacrafter.gui.tag.queued";
         case PLANNED -> "mekacrafter.gui.tag.planned";
         case BLOCKED -> "mekacrafter.gui.tag.blocked";
         case RUNNING -> isPlanningMessage(job.detailMessage()) ? "mekacrafter.gui.tag.planning" : "mekacrafter.gui.tag.running";
         case COMPLETED -> "mekacrafter.gui.tag.completed";
         case FAILED -> "mekacrafter.gui.tag.failed";
         case CANCELLED -> "mekacrafter.gui.tag.cancelled";
      };
   }

   private static boolean isPlanningMessage(String key) {
      return key.contains("planning") || key.contains("job_planning") || key.contains("waiting_intermediate");
   }

   public void onClick(Supplier<IScrollableSlot> slotProvider, int button, boolean hasShiftDown, ItemStack heldItem) {
      IScrollableSlot slot = slotProvider.get();
      if (slot instanceof MekaCrafterScreen.CraftableSlot craftableSlot) {
         this.selected = craftableSlot.identity();
         this.startButton.active = ((MekaCrafterBlockEntity)this.tile).isFrequencyBoundForGui();
      }
   }

   private void refreshCraftables() {
      List<ItemStack> filtered = CraftableItemCatalog.filtered(this.searchField == null ? "" : this.searchField.getText());
      List<MekaCrafterScreen.CraftableSlot> updated = new ArrayList<>(filtered.size());

      for (ItemStack stack : filtered) {
         updated.add(new MekaCrafterScreen.CraftableSlot(stack.copyWithCount(1)));
      }

      this.craftables = List.copyOf(updated);
      if (this.selected != null && this.craftables.stream().noneMatch(slot -> slot.identity().equals(this.selected))) {
         this.selected = null;
      }

      if (this.startButton != null) {
         this.startButton.active = this.selected != null && ((MekaCrafterBlockEntity)this.tile).isFrequencyBoundForGui();
      }
   }

   private void startCraft() {
      if (this.selected != null && ((MekaCrafterBlockEntity)this.tile).isFrequencyBoundForGui()) {
         long amount = 1L;

         try {
            amount = Math.max(1L, Long.parseLong(this.amountField.getText().trim()));
         } catch (NumberFormatException var4) {
         }

         net.neoforged.neoforge.client.network.ClientPacketDistributor.sendToServer(
            new C2SStartMachineCraftPacket(((MekaCrafterBlockEntity)this.tile).getBlockPos(), this.selected, amount), new CustomPacketPayload[0]
         );
         this.requestSnapshot(true);
      }
   }

   private AutoCraftJob selectedQueueJob() {
      if (this.queueList != null && this.queueList.hasSelection()) {
         int index = this.queueList.getSelection();
         if (index >= 0 && index < this.queueEntries.size()) {
            AutoCraftJob job = this.queueEntries.get(index);
            return job.state().isTerminal() ? null : job;
         } else {
            return null;
         }
      } else {
         return null;
      }
   }

   private void cancelSelectedJob() {
      AutoCraftJob job = this.selectedQueueJob();
      if (job != null) {
         net.neoforged.neoforge.client.network.ClientPacketDistributor.sendToServer(
            new C2SCancelMachineJobPacket(((MekaCrafterBlockEntity)this.tile).getBlockPos(), job.jobId()), new CustomPacketPayload[0]
         );
         this.queueList.clearSelection();
         this.requestSnapshot(true);
      }
   }

   private void toggleMissingWindow() {
      if (this.missingWindow != null) {
         this.missingWindow.close();
      } else {
         this.openMissingWindow();
      }
   }

   private void openMissingWindow() {
      int x = GuiMissingItemsWindow.openX(this, (this.imageWidth - 200) / 2);
      int y = GuiMissingItemsWindow.openY(this, 40);
      this.missingWindow = new GuiMissingItemsWindow(
         this,
         x,
         y,
         () -> this.snapshot() == null ? List.of() : this.snapshot().missing(),
         () -> net.neoforged.neoforge.client.network.ClientPacketDistributor.sendToServer(new C2SClearMachineMissingPacket(((MekaCrafterBlockEntity)this.tile).getBlockPos()), new CustomPacketPayload[0])
      );
      this.missingWindow.setTabListeners(window -> this.missingWindow = null, window -> {});
      this.addWindow(this.missingWindow);
   }

   public void removeWindow(GuiWindow window) {
      super.removeWindow(window);
      if (window == this.missingWindow) {
         this.missingWindow = null;
      }
   }

   private void requestSnapshot(boolean force) {
      if (this.minecraft != null && this.minecraft.level != null) {
         long gameTime = this.minecraft.level.getGameTime();
         MekaCrafterMachineState state = ((MekaCrafterMenu)this.menu).machineState();
         int interval = state != MekaCrafterMachineState.RUNNING
               && state != MekaCrafterMachineState.PLANNING_ASYNC
               && state != MekaCrafterMachineState.PLANNING_QUEUED
            ? 20
            : 5;
         if (force || gameTime - this.lastSnapshotRequest >= interval) {
            this.lastSnapshotRequest = gameTime;
            net.neoforged.neoforge.client.network.ClientPacketDistributor.sendToServer(new C2SRequestMachineSnapshotPacket(((MekaCrafterBlockEntity)this.tile).getBlockPos()), new CustomPacketPayload[0]);
         }
      }
   }

   private List<Component> statusLines() {
      MachineClientState.Snapshot snapshot = this.snapshot();
      List<Component> lines = new ArrayList<>(3);
      if (((MekaCrafterBlockEntity)this.tile).isFrequencyBoundForGui()) {
         String frequency = snapshot != null && !snapshot.frequencyName().isBlank() ? snapshot.frequencyName() : "QIO";
         lines.add(Component.translatable("mekacrafter.gui.frequency", new Object[]{frequency}));
      } else {
         lines.add(Component.translatable("mekacrafter.gui.no_frequency"));
      }

      lines.add(Component.translatable("mekacrafter.gui.state", new Object[]{this.stateText(snapshot)}));
      lines.add(
         Component.translatable(
            "mekacrafter.gui.usage",
            new Object[]{energyDisplayOf(((MekaCrafterBlockEntity)this.tile).visualUsage), ((MekaCrafterMenu)this.menu).energyUpgrades()}
         )
      );
      return lines;
   }

   private Component stateText(MachineClientState.Snapshot snapshot) {
      if (snapshot != null && "block.mekacrafter.refund_pending".equals(snapshot.statusKey())) return shortStatus(snapshot.statusKey());
      AutoCraftJob active = activeJob(snapshot);
      return active != null && !active.detailMessage().isBlank() ? shortStatus(active.detailMessage()) : shortStatus(this.machineStateKey());
   }

   private List<Component> detailLines() {
      MachineClientState.Snapshot snapshot = this.snapshot();
      List<Component> lines = new ArrayList<>(3);
      AutoCraftJob goal = goalJob(snapshot);
      AutoCraftJob active = activeJob(snapshot);
      if (goal != null) {
         lines.add(Component.translatable("mekacrafter.gui.job", new Object[]{goal.targetItem().toStack(1).getHoverName(), goal.requestedAmount()}));
      } else if (this.selected != null) {
         lines.add(Component.translatable("mekacrafter.gui.selected", new Object[]{this.selected.toStack(1).getHoverName()}));
      } else {
         lines.add(Component.translatable("mekacrafter.gui.no_selection"));
      }

      if (active != null && active.intermediateJob()) {
         lines.add(Component.translatable("mekacrafter.gui.now", new Object[]{active.targetItem().toStack(1).getHoverName(), active.requestedAmount()}));
      } else if (active != null) {
         lines.add(shortStatus(active.detailMessage().isBlank() ? this.machineStateKey() : active.detailMessage()));
      } else if (goal == null && this.selected != null) {
         lines.add(
            Component.translatable(((MekaCrafterBlockEntity)this.tile).isFrequencyBoundForGui() ? "mekacrafter.gui.hint_start" : "mekacrafter.gui.hint_bind")
         );
      } else {
         lines.add(shortStatus(this.machineStateKey()));
      }

      if (snapshot != null && !snapshot.missing().isEmpty()) {
         StackAmount first = snapshot.missing().get(0);
         int more = snapshot.missing().size() - 1;
         lines.add(
            more > 0
               ? Component.translatable("mekacrafter.gui.missing_summary_more", new Object[]{first.displayNameOrFallback(), first.amount(), more})
               : Component.translatable("mekacrafter.gui.missing_summary", new Object[]{first.displayNameOrFallback(), first.amount()})
         );
      } else if (goal != null) {
         lines.add(Component.translatable("mekacrafter.gui.jobs_done", new Object[]{completedJobs(snapshot, goal), relatedJobs(snapshot, goal)}));
      } else {
         lines.add(Component.translatable("mekacrafter.gui.catalog_hint"));
      }

      return lines;
   }

   private double progressLevel() {
      MachineClientState.Snapshot snapshot = this.snapshot();
      AutoCraftJob active = activeJob(snapshot);
      if (active == null) {
         return 0.0;
      } else if (active.state() == JobState.RUNNING && isPlanningMessage(active.detailMessage())) {
         return active.progressUnits() % 40 / 40.0;
      } else {
         return active.hasProgress() && active.progressTotalUnits() > 0 ? Math.min(1.0, (double)active.progressUnits() / active.progressTotalUnits()) : 0.0;
      }
   }

   private Component progressText() {
      MachineClientState.Snapshot snapshot = this.snapshot();
      AutoCraftJob active = activeJob(snapshot);
      if (active == null) {
         return Component.translatable("mekacrafter.gui.no_job");
      } else if (active.state() == JobState.RUNNING && isPlanningMessage(active.detailMessage())) {
         return Component.translatable("mekacrafter.gui.planning_elapsed", new Object[]{active.progressUnits() / 20});
      } else {
         return active.hasProgress() && active.progressTotalUnits() > 0
            ? Component.translatable(
               "mekacrafter.gui.progress_value",
               new Object[]{percent(active.progressUnits(), active.progressTotalUnits()), active.progressUnits(), active.progressTotalUnits()}
            )
            : Component.translatable("mekacrafter.gui.tag.queued");
      }
   }

   private Component progressTooltip() {
      MachineClientState.Snapshot snapshot = this.snapshot();
      Component overall = (Component)(snapshot != null && snapshot.overallProgressTotal() > 0
         ? Component.translatable("mekacrafter.gui.progress_overall", new Object[]{percent(snapshot.overallProgress(), snapshot.overallProgressTotal())})
         : this.progressText());
      int required = ((MekaCrafterBlockEntity)this.tile).getCurrentRecipeProgressRequired();
      if (required > 0 && ((MekaCrafterBlockEntity)this.tile).getExecutionEnergyTotal() > 0L) {
         int ticksLeft = Math.max(0, required - ((MekaCrafterBlockEntity)this.tile).getCurrentRecipeProgress());
         return Component.translatable(
            "mekacrafter.gui.progress_energy",
            new Object[]{overall, energyDisplayOf(((MekaCrafterBlockEntity)this.tile).getExecutionEnergyTotal()), formatTicks(ticksLeft)}
         );
      } else {
         return overall;
      }
   }

   private static String formatTicks(long ticks) {
      long seconds = ticks / 20L;
      long hours = seconds / 3600L;
      long minutes = seconds % 3600L / 60L;
      long rest = seconds % 60L;
      return hours > 0L ? String.format("%d:%02d:%02d", hours, minutes, rest) : String.format("%d:%02d", minutes, rest);
   }

   private static int percent(long value, long total) {
      return total <= 0L ? 0 : (int)Math.min(100L, Math.round(value * 100.0 / total));
   }

   private MachineClientState.Snapshot snapshot() {
      return MachineClientState.get(((MekaCrafterBlockEntity)this.tile).getBlockPos());
   }

   private String machineStateKey() {
      return switch (((MekaCrafterMenu)this.menu).machineState()) {
         case IDLE -> ((MekaCrafterBlockEntity)this.tile).isFrequencyBoundForGui() ? "block.mekacrafter.idle" : "block.mekacrafter.no_frequency_bound";
         case PLANNING_QUEUED -> "block.mekacrafter.planning_queued";
         case PLANNING_ASYNC -> "block.mekacrafter.planning_progress";
         case RUNNING -> "block.mekacrafter.running";
         case ERROR -> "block.mekacrafter.plan_failed";
      };
   }

   private static AutoCraftJob activeJob(MachineClientState.Snapshot snapshot) {
      if (snapshot == null) {
         return null;
      }

      for (AutoCraftJob job : snapshot.jobs()) {
         if (!job.state().isTerminal()) {
            return job;
         }
      }

      return null;
   }

   private static AutoCraftJob goalJob(MachineClientState.Snapshot snapshot) {
      if (snapshot != null && !snapshot.jobs().isEmpty()) {
         for (AutoCraftJob job : snapshot.jobs()) {
            if (!job.state().isTerminal() && !job.intermediateJob()) {
               return job;
            }
         }

         return null;
      } else {
         return null;
      }
   }

   private static int completedJobs(MachineClientState.Snapshot snapshot, AutoCraftJob goal) {
      return (int)snapshot.jobs().stream().filter(job -> job.rootJobId().equals(goal.rootJobId()) && job.state() == JobState.COMPLETED).count();
   }

   private static int relatedJobs(MachineClientState.Snapshot snapshot, AutoCraftJob goal) {
      return (int)snapshot.jobs().stream().filter(job -> job.rootJobId().equals(goal.rootJobId())).count();
   }

   private static Component shortStatus(String messageKey) {
      return switch (messageKey) {
         case "block.mekacrafter.planning_progress", "block.mekacrafter.planning_started", "mekacrafter.message.job_planning", "block.mekacrafter.planning_queued", "mekacrafter.message.preview_pending" -> Component.translatable(
            "mekacrafter.gui.state_planning"
         );
         case "block.mekacrafter.running", "mekacrafter.message.job_executing" -> Component.translatable("mekacrafter.gui.state_running");
         case "block.mekacrafter.waiting_energy" -> Component.translatable("mekacrafter.gui.state_waiting_energy");
         case "block.mekacrafter.waiting_intermediate" -> Component.translatable("mekacrafter.gui.state_waiting_intermediate");
         case "block.mekacrafter.completed", "mekacrafter.message.job_completed" -> Component.translatable("mekacrafter.gui.state_completed");
         case "block.mekacrafter.plan_failed", "mekacrafter.message.execution_failed", "mekacrafter.message.missing_materials" -> Component.translatable(
            "mekacrafter.gui.state_blocked"
         );
         case "block.mekacrafter.idle", "block.mekacrafter.job_queued" -> Component.translatable("mekacrafter.gui.state_idle");
         case "block.mekacrafter.no_frequency_bound" -> Component.translatable("mekacrafter.gui.state_unbound");
         default -> Component.translatable(messageKey);
      };
   }

   private record CraftableSlot(ItemResource itemType, UUID itemUUID, long count, ItemIdentity identity) implements IScrollableSlot {
      public String getModID() { return getRegistryName().getNamespace(); }

      private CraftableSlot(ItemStack stack) {
         this(
            ItemResource.of(stack),
            UUID.nameUUIDFromBytes(ItemIdentity.of(stack).save().toString().getBytes(StandardCharsets.UTF_8)),
            1L,
            ItemIdentity.of(stack)
         );
      }
   }
}
