package com.mekacrafter.common.content.tile;

import com.mekacrafter.common.registration.ModBlocks;
import com.mekacrafter.common.registration.ModDataComponents;
import com.mekacrafter.compat.mekanism.qio.MekanismQioContextResolver;
import com.mekacrafter.compat.mekanism.qio.QioFrequencyBridge;
import com.mekacrafter.crafting.execution.ReservedInputBuffer;
import com.mekacrafter.crafting.job.AutoCraftJob;
import com.mekacrafter.crafting.job.JobState;
import com.mekacrafter.crafting.planning.PlanningTaskManager;
import com.mekacrafter.crafting.planning.PlanningTaskManagerRegistry;
import com.mekacrafter.crafting.recipe.CraftPlan;
import com.mekacrafter.crafting.recipe.CraftPlanResult;
import com.mekacrafter.crafting.recipe.RecipePlanner;
import com.mekacrafter.crafting.request.AutoCraftRequest;
import com.mekacrafter.crafting.simulation.QioInventorySnapshot;
import com.mekacrafter.model.FrequencyTarget;
import com.mekacrafter.model.ItemIdentity;
import com.mekacrafter.model.StackAmount;
import com.mekacrafter.network.packet.S2CJobNotificationPacket;
import com.mekacrafter.util.LangKeys;
import com.mekacrafter.util.ModLog;
import com.mekacrafter.util.NbtCodecs;
import com.mekacrafter.terminal.Terminal;
import net.minecraft.network.chat.Component;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.Map.Entry;
import mekanism.api.AutomationType;
import mekanism.api.IContentsListener;
import mekanism.api.upgrade.UpgradeIds;
import mekanism.common.capabilities.energy.MachineEnergyContainer;
import mekanism.common.capabilities.holder.single.BasicSingleHolder;
import mekanism.common.capabilities.holder.single.ISingleContainerHolder;
import mekanism.api.energy.IEnergyContainer;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import mekanism.common.inventory.container.MekanismContainer;
import mekanism.common.inventory.container.sync.SyncableBoolean;
import mekanism.common.inventory.container.sync.SyncableEnum;
import mekanism.common.inventory.container.sync.SyncableInt;
import mekanism.common.inventory.container.sync.SyncableLong;
import mekanism.common.tile.base.TileEntityMekanism;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup.Provider;
import net.minecraft.core.component.DataComponentMap.Builder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.component.DataComponentGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

public class MekaCrafterBlockEntity extends TileEntityMekanism {
   private static final String NBT_LAST_CONFIGURATOR = "LastConfigurator";
   private static final String NBT_BOUND_FREQUENCY = "BoundFrequency";
   private static final String NBT_RESERVED_INPUTS = "ReservedInputs";
   private static final int FULL_PLAN_MAX_OPERATIONS = 16777216;
   private static final long MAIN_THREAD_ESTIMATE_TIME_NANOS = 5_000_000L;
   private static final int MAX_JOBS = 24;
   private static final String NBT_JOBS = "Jobs";
   private static final String WAITING_INTERMEDIATE_MESSAGE = "block.mekacrafter.waiting_intermediate";
   private MachineEnergyContainer<MekaCrafterBlockEntity> energyContainer;
   @Nullable
   private UUID lastConfigurator;
   @Nullable
   private FrequencyTarget boundFrequency;
   private MekaCrafterMachineState machineState = MekaCrafterMachineState.IDLE;
   @Nullable
   private AutoCraftRequest pendingRequest;
   @Nullable
   private CraftPlan plannedCraft;
   private int planningTicks;
   private int planningCooldownTicks;
   private long nextRefundAttempt;
   private int executionTicks;
   private int executionTicksRequired;
   private long executionEnergyTotal;
   private boolean planningForExecution;
   private String statusMessageKey = "";
   private boolean clientFrequencyBound;
   private final List<AutoCraftJob> jobs = new ArrayList<>();
   @Nullable
   private UUID activeJobId;
   private List<StackAmount> lastMissingStacks = List.of();
   private final Map<ItemIdentity, Long> reservedInputs = new LinkedHashMap<>();
   public long visualUsage;
   @Nullable
   private PlanningTaskManager planningTaskManager;
   @Nullable
   private UUID activePlanningTaskId;

   public MekaCrafterBlockEntity(BlockPos pos, BlockState state) {
      super(ModBlocks.MEKACRAFTER, pos, state);
   }

   @NotNull
   protected ISingleContainerHolder<IEnergyContainer> getInitialEnergyContainer(IContentsListener listener) {
      this.energyContainer = MachineEnergyContainer.input(this, listener);
      return new BasicSingleHolder<>(this.energyContainer, this::getDirection, null, null);
   }

   protected boolean onUpdateServer(ServerLevel level) {
      boolean sendUpdatePacket = super.onUpdateServer(level);
      this.setActive(this.machineState == MekaCrafterMachineState.PLANNING_ASYNC || this.machineState == MekaCrafterMachineState.RUNNING);
      Terminal.track(this);
      this.tickMachine();
      if (!rules.isEmpty() && Math.floorMod(level.getGameTime()+worldPosition.asLong(),200)==0) maintain(level);
      return sendUpdatePacket;
   }

   private void tickMachine() {
      if (this.machineState == MekaCrafterMachineState.PLANNING_QUEUED && this.level != null && this.level.getServer() != null) {
         this.tickPlanningQueued(this.level.getServer());
      } else if (this.machineState == MekaCrafterMachineState.PLANNING_ASYNC && this.level != null && this.level.getServer() != null) {
         this.tickPlanningAsync(this.level.getServer());
      } else if (this.machineState == MekaCrafterMachineState.RUNNING && this.level != null && this.level.getServer() != null) {
         this.tickExecution(this.level.getServer());
      } else if (this.machineState == MekaCrafterMachineState.IDLE) {
         if (!this.reservedInputs.isEmpty()) {
            if (this.level == null || this.level.getServer() == null || level.getGameTime() < nextRefundAttempt) {
               return;
            }

            nextRefundAttempt = level.getGameTime() + 20;
            Optional<QioFrequencyBridge> bridge = this.resolveBoundFrequency(this.level.getServer());
            if (!bridge.isPresent()) {
               return;
            }

            if (!this.releaseReservedInputs(bridge.get())) return;
         }

         this.startNextQueuedJob();
      }
   }



   public boolean canAccessFrequency(Player player) {
      return boundFrequency == null || boundFrequency.canAccess(player.getUUID());
   }

   public boolean canRebind(Player player) {
      return canAccessFrequency(player) && reservedInputs.isEmpty() && jobs.stream().allMatch(job -> job.state().isTerminal());
   }

   public void bindToPlayerFrequency(Player player, FrequencyTarget target) {
      if (!target.equals(boundFrequency)) rules.clear();
      this.lastConfigurator = player.getUUID();
      this.boundFrequency = target;
      this.markForSave();
      ModLog.info("Bound MekaCrafter at {} to frequency {} for player {}.", this.worldPosition, target.name(), player.getGameProfile().name());
   }

   public Optional<QioFrequencyBridge> resolveBoundFrequency(MinecraftServer server) {
      return this.boundFrequency == null ? Optional.empty() : MekanismQioContextResolver.resolveFrequency(server, this.boundFrequency);
   }

   public MekaCrafterBlockEntity.EnqueueResult enqueueCraftWithStatus(Player player, ItemStack targetStack, long amount) {
      return enqueue(player, targetStack, amount, "");
   }

   public EnqueueResult enqueue(Player player, ItemStack targetStack, long amount, String recipe) {
      if (this.boundFrequency == null) {
         this.statusMessageKey = "block.mekacrafter.no_frequency_bound";
         this.markForSave();
         return new MekaCrafterBlockEntity.EnqueueResult(false, "block.mekacrafter.no_frequency_bound");
      }

      if (!targetStack.isEmpty() && amount > 0L && amount <= 9_999_999L) {
         if (jobs.size() >= MAX_JOBS) jobs.stream().filter(j -> j.state().isTerminal())
            .min(Comparator.comparingLong(AutoCraftJob::updatedGameTime)).ifPresent(jobs::remove);
         if (this.jobs.size() >= MAX_JOBS) {
            this.statusMessageKey = LangKeys.QUEUE_FULL;
            this.markForSave();
            return new MekaCrafterBlockEntity.EnqueueResult(false, LangKeys.QUEUE_FULL);
         } else {
            AutoCraftJob job = new AutoCraftJob(
               UUID.randomUUID(),
               this.boundFrequency,
               player.getUUID(),
               ItemIdentity.of(targetStack),
               amount,
               this.level == null ? 0L : this.level.getGameTime()
            );
            job.lockRecipe(recipe);
            this.jobs.add(job);
            this.statusMessageKey = "block.mekacrafter.job_queued";
            this.lastMissingStacks = List.of();
            this.markForSave();
            return new MekaCrafterBlockEntity.EnqueueResult(true, "block.mekacrafter.job_queued");
         }
      } else {
         this.statusMessageKey = LangKeys.INVALID_AMOUNT;
         this.markForSave();
         return new MekaCrafterBlockEntity.EnqueueResult(false, LangKeys.INVALID_AMOUNT);
      }
   }

   public int energyUpgrades() {
      return level == null ? 0 : getUpgradeLookup(level.registryAccess()).get(UpgradeIds.ENERGY).map(this::getUpgrades).orElse(0);
   }

   public MekaCrafterMachineState getMachineState() {
      return this.machineState;
   }

   public String getStatusMessageKey() {
      return this.statusMessageKey;
   }

   public List<AutoCraftJob> getJobs() {
      List<AutoCraftJob> ordered = new ArrayList<>();
      AutoCraftJob activeJob = this.getActiveJob();
      if (activeJob != null) {
         ordered.add(activeJob);
      }

      this.jobs
         .stream()
         .filter(job -> activeJob == null || !job.jobId().equals(activeJob.jobId()))
         .sorted(Comparator.comparingLong(AutoCraftJob::createdGameTime).reversed())
         .forEach(ordered::add);
      return List.copyOf(ordered);
   }

   public boolean isFrequencyBoundForGui() {
      return this.level != null && this.level.isClientSide() ? this.clientFrequencyBound : this.boundFrequency != null;
   }

   @Nullable
   public FrequencyTarget getBoundFrequency() {
      return this.boundFrequency;
   }

   public ItemStack getCurrentRecipeOutput() {
      AutoCraftJob activeJob = this.getActiveJob();
      return activeJob != null && this.executionTicksRequired > 0 ? activeJob.targetItem().toStack(1) : ItemStack.EMPTY;
   }

   public int getCurrentRecipeIndex() {
      return this.executionTicksRequired > 0 ? 1 : 0;
   }

   public int getCurrentRecipeTotal() {
      return this.executionTicksRequired > 0 ? 1 : 0;
   }

   public int getCurrentRecipeProgress() {
      return this.executionTicksRequired <= 0 ? 0 : this.executionTicks;
   }

   public int getCurrentRecipeProgressRequired() {
      return this.executionTicksRequired;
   }

   public long getExecutionEnergyTotal() {
      return this.executionEnergyTotal;
   }

   public int getOverallProgressUnits() {
      AutoCraftJob goal = this.getGoalJob();
      if (goal == null) {
         return 0;
      }

      UUID rootId = goal.rootJobId();
      List<AutoCraftJob> related = this.jobs.stream().filter(job -> job.rootJobId().equals(rootId)).toList();
      if (related.isEmpty()) {
         return 0;
      }

      int completedJobs = (int)related.stream().filter(job -> job.state() == JobState.COMPLETED).count();
      AutoCraftJob current = related.stream().filter(job -> !job.state().isTerminal()).findFirst().orElse(null);
      int currentUnits = 0;
      if (current != null && current.hasProgress()) {
         currentUnits = (int)Math.round((double)current.progressUnits() / Math.max(1, current.progressTotalUnits()) * 1000.0);
      }

      return completedJobs * 1000 + currentUnits;
   }

   public int getOverallProgressRequired() {
      AutoCraftJob goal = this.getGoalJob();
      if (goal == null) {
         return 0;
      }

      long totalJobs = this.jobs.stream().filter(job -> job.rootJobId().equals(goal.rootJobId())).count();
      return (int)Math.max(0L, totalJobs * 1000L);
   }

   public List<StackAmount> getLastMissingStacks() {
      return !this.lastMissingStacks.isEmpty() ? List.copyOf(this.lastMissingStacks) : MachineJobQueue.collectVisibleMissingStacks(this.jobs);
   }

   public void addContainerTrackers(MekanismContainer container) {
      super.addContainerTrackers(container);
      container.track(
         SyncableEnum.create(MekaCrafterMachineState::byIndex, MekaCrafterMachineState.IDLE, () -> this.machineState, value -> this.machineState = value)
      );
      container.track(SyncableInt.create(() -> this.executionTicks, value -> this.executionTicks = value));
      container.track(SyncableInt.create(() -> this.executionTicksRequired, value -> this.executionTicksRequired = value));
      container.track(SyncableLong.create(() -> this.executionEnergyTotal, value -> this.executionEnergyTotal = value));
      container.track(SyncableLong.create(() -> this.visualUsage, value -> this.visualUsage = value));
      container.track(SyncableBoolean.create(() -> this.boundFrequency != null, value -> this.clientFrequencyBound = value));
   }

   public void loadAdditional(ValueInput input) {
      super.loadAdditional(input);
      Provider provider = input.lookup();
      CompoundTag tag = input.read("MekaCrafter", CompoundTag.CODEC).orElseGet(CompoundTag::new);
      this.lastConfigurator = tag.contains("LastConfigurator") ? tag.read("LastConfigurator", net.minecraft.core.UUIDUtil.CODEC).orElseThrow() : null;
      this.boundFrequency = tag.contains("BoundFrequency") ? FrequencyTarget.load(tag.getCompoundOrEmpty("BoundFrequency")) : null;
      this.clientFrequencyBound = this.boundFrequency != null;
      rules.clear();
      for (var item : tag.getListOrEmpty("StockRules")) {
         if (item instanceof CompoundTag rule) rules.put(rule.getStringOr("id",""), rule.getIntOr("count",0));
      }
      this.jobs.clear();
      this.jobs.addAll(NbtCodecs.readCompoundList(tag, "Jobs", provider, AutoCraftJob::load));
      this.reservedInputs.clear();
      NbtCodecs.readCompoundList(tag, "ReservedInputs", provider, StackAmount::load).forEach(stack -> this.reservedInputs.put(stack.stack(), stack.amount()));
      this.jobs.stream().filter(job -> !job.state().isTerminal()).forEach(job -> job.updateState(JobState.QUEUED, job.updatedGameTime(), "", List.of()));
      this.activeJobId = null;
      this.activePlanningTaskId = null;
      this.machineState = MekaCrafterMachineState.IDLE;
      this.pendingRequest = null;
      this.plannedCraft = null;
      this.planningTicks = 0;
      this.planningCooldownTicks = 0;
      this.executionTicks = 0;
      this.executionTicksRequired = 0;
      this.executionEnergyTotal = 0L;
      this.planningForExecution = false;
      this.statusMessageKey = "";
      this.lastMissingStacks = List.of();
   }

   public void saveAdditional(ValueOutput output) {
      super.saveAdditional(output);
      Provider provider = level == null ? null : level.registryAccess();
      CompoundTag tag = new CompoundTag();
      if (this.lastConfigurator != null) {
         tag.store("LastConfigurator", net.minecraft.core.UUIDUtil.CODEC, this.lastConfigurator);
      }

      if (this.boundFrequency != null) {
         tag.put("BoundFrequency", this.boundFrequency.save());
      }

      var list = new net.minecraft.nbt.ListTag();
      rules.forEach((id, count) -> {
         var rule = new CompoundTag();
         rule.putString("id",id);
         rule.putInt("count",count);
         list.add(rule);
      });
      tag.put("StockRules",list);
      tag.put("Jobs", NbtCodecs.writeList(this.jobs, provider, AutoCraftJob::save));
      tag.put("ReservedInputs", NbtCodecs.writeList(this.flattenReservedInputs(), provider, StackAmount::save));
      output.store("MekaCrafter", CompoundTag.CODEC, tag);
   }

   protected void collectImplicitComponents(@NotNull Builder builder) {
      super.collectImplicitComponents(builder);
      if (this.boundFrequency != null) {
         builder.set(ModDataComponents.BOUND_FREQUENCY, this.boundFrequency);
      }

      if (this.lastConfigurator != null) {
         builder.set(ModDataComponents.LAST_CONFIGURATOR, this.lastConfigurator);
      }

      List<StackAmount> reserved = this.flattenReservedInputs();
      if (!reserved.isEmpty()) {
         builder.set(ModDataComponents.RESERVED_INPUTS, List.copyOf(reserved));
      }
   }

   protected void applyImplicitComponents(@NotNull DataComponentGetter input) {
      super.applyImplicitComponents(input);
      FrequencyTarget frequency = (FrequencyTarget)input.get(ModDataComponents.BOUND_FREQUENCY);
      if (frequency != null) {
         this.boundFrequency = frequency;
         this.clientFrequencyBound = true;
      }

      UUID configurator = (UUID)input.get(ModDataComponents.LAST_CONFIGURATOR);
      if (configurator != null) {
         this.lastConfigurator = configurator;
      }

      List<StackAmount> reserved = (List<StackAmount>)input.get(ModDataComponents.RESERVED_INPUTS);
      if (reserved != null) {
         this.reservedInputs.clear();
         reserved.forEach(stack -> this.reservedInputs.merge(stack.stack(), stack.amount(), Long::sum));
      }
   }

   public void removeComponentsFromTag(ValueOutput output) {
      super.removeComponentsFromTag(output);
      output.discard("MekaCrafter");
   }

   @Override
   public void setRemoved() {
      super.setRemoved();
      if (this.level instanceof ServerLevel && this.activePlanningTaskId != null && this.planningTaskManager != null) {
         this.planningTaskManager.cancelTask(this.activePlanningTaskId);
         this.activePlanningTaskId = null;
      }
   }

   private void tickPlanningQueued(MinecraftServer server) {
      AutoCraftJob activeJob = this.getActiveJob();
      if (this.pendingRequest != null && activeJob != null) {
         if (this.planningTaskManager == null && this.level instanceof ServerLevel serverLevel) {
            this.planningTaskManager = PlanningTaskManagerRegistry.getInstance().getManagerForLevel(serverLevel);
         }

         if (this.planningTaskManager == null) {
            this.failActiveJob(server, activeJob, "mekacrafter.message.planning_manager_unavailable", List.of());
         } else {
            Optional<QioFrequencyBridge> bridge = this.resolveBoundFrequency(server);
            if (bridge.isEmpty()) {
               this.failActiveJob(server, activeJob, "mekacrafter.message.no_qio_frequency", List.of());
            } else {
               QioInventorySnapshot snapshot = bridge.get().createSnapshot();
               if (!this.reservedInputs.isEmpty()) {
                  for (Entry<ItemIdentity, Long> entry : this.reservedInputs.entrySet()) {
                     snapshot.consume(entry.getKey(), entry.getValue());
                  }

                  ModLog.debug("Machine {} planning queued with {} reserved inputs accounted for.", this.worldPosition, this.reservedInputs.size());
               }

               List<AutoCraftJob> queueReservations = this.queuedJobsBeforeActive();
               UUID taskId = this.planningTaskManager.submitPlanningTask(this.activeJobId, this.pendingRequest, snapshot, queueReservations);
               if (taskId == null) {
                  this.failActiveJob(server, activeJob, "mekacrafter.message.planning_task_submit_failed", List.of());
               } else {
                  this.activePlanningTaskId = taskId;
                  this.machineState = MekaCrafterMachineState.PLANNING_ASYNC;
                  this.statusMessageKey = "block.mekacrafter.planning_progress";
                  activeJob.updateState(
                     JobState.RUNNING,
                     this.level.getGameTime(),
                     "block.mekacrafter.planning_progress",
                     List.of(),
                     this.planningTicks,
                     this.planningProgressTotalTicks()
                  );
                  ModLog.debug("Machine {} submitted planning task {} to async executor.", this.worldPosition, taskId);
                  this.markForSave();
               }
            }
         }
      } else {
         this.resetToIdle("block.mekacrafter.idle");
      }
   }

   private void tickPlanningAsync(MinecraftServer server) {
      AutoCraftJob activeJob = this.getActiveJob();
      if (this.pendingRequest != null && activeJob != null && this.activePlanningTaskId != null) {
         if (this.planningTaskManager == null && this.level instanceof ServerLevel serverLevel) {
            this.planningTaskManager = PlanningTaskManagerRegistry.getInstance().getManagerForLevel(serverLevel);
         }

         if (this.planningTaskManager == null) {
            this.failActiveJob(server, activeJob, "mekacrafter.message.planning_manager_unavailable", List.of());
         } else if (!this.planningTaskManager.hasTask(this.activePlanningTaskId)) {
            ModLog.warn("Machine {} lost planning task {}; the job will be planned again.", this.worldPosition, this.activePlanningTaskId);
            this.activePlanningTaskId = null;
            activeJob.updateState(JobState.QUEUED, this.level.getGameTime(), "block.mekacrafter.job_queued", List.of());
            this.resetToIdle("block.mekacrafter.job_queued", true);
         } else {
            Optional<CraftPlanResult> resultOpt = this.planningTaskManager.pollResult(this.activePlanningTaskId);
            if (resultOpt.isEmpty()) {
               if (this.consumeTickEnergy(activeJob, this.planningTicks, this.planningProgressTotalTicks())) {
                  this.planningTicks++;
                  this.statusMessageKey = "block.mekacrafter.planning_progress";
                  activeJob.updateState(
                     JobState.RUNNING,
                     this.level.getGameTime(),
                     "block.mekacrafter.planning_progress",
                     List.of(),
                     this.planningTicks,
                     this.planningProgressTotalTicks()
                  );
               }
            } else {
               this.activePlanningTaskId = null;
               CraftPlanResult result = resultOpt.get();
               Optional<QioFrequencyBridge> bridge = this.resolveBoundFrequency(server);
               if (bridge.isEmpty()) {
                  this.failActiveJob(server, activeJob, "mekacrafter.message.no_qio_frequency", List.of());
               } else if (!result.success() || result.plan() == null) {
                  this.failActiveJob(
                     server,
                     activeJob,
                     result.messageKey().isEmpty() ? "block.mekacrafter.plan_failed" : result.messageKey(),
                     result.missing(),
                     result.missing().isEmpty()
                  );
               } else if (!this.planningForExecution) {
                  activeJob.clearPlanningGuards();
                  activeJob.updateState(JobState.PLANNED, this.level.getGameTime(), "mekacrafter.message.job_planning", List.of());
                  this.lastMissingStacks = List.of();
                  this.statusMessageKey = "mekacrafter.message.job_planning";
                  ModLog.info("Machine {} preflighted {} successfully for later execution.", this.worldPosition, this.pendingRequest.target().itemId());
                  this.resetToIdle("mekacrafter.message.job_planning");
                  this.startNextQueuedJob();
               } else {
                  ReservedInputBuffer.ReserveResult reserveResult = ReservedInputBuffer.reserveInputs(result.plan(), bridge.get());
                  if (!reserveResult.success()) {
                     this.failActiveJob(server, activeJob, reserveResult.messageKey(), reserveResult.missing());
                  } else {
                     this.reservedInputs.clear();
                     this.reservedInputs.putAll(reserveResult.reserved());
                     this.markForSave();
                     this.plannedCraft = result.plan();
                     this.machineState = MekaCrafterMachineState.RUNNING;
                     this.executionTicks = 0;
                     this.executionTicksRequired = CraftWorkModel.ticksForPlan(this.plannedCraft);
                     this.executionEnergyTotal = CraftWorkModel.energyForTicks(this.executionTicksRequired, this.energyContainer.getEnergyPerTick());
                     this.lastMissingStacks = List.of();
                     this.statusMessageKey = "block.mekacrafter.running";
                     activeJob.updateState(JobState.RUNNING, this.level.getGameTime(), "block.mekacrafter.running", List.of(), 0, this.executionTicksRequired);
                     ModLog.info(
                        "Machine {} planned full craft for {}: {} crafts, {} ticks, {} FE at {} FE/t.",
                        this.worldPosition,
                        this.pendingRequest.target().itemId(),
                        CraftWorkModel.totalCrafts(this.plannedCraft),
                        this.executionTicksRequired,
                        this.executionEnergyTotal,
                        this.energyContainer.getEnergyPerTick()
                     );
                     this.markForSave();
                  }
               }
            }
         }
      } else {
         this.resetToIdle("block.mekacrafter.idle");
      }
   }

   private void tickExecution(MinecraftServer server) {
      AutoCraftJob activeJob = this.getActiveJob();
      if (this.plannedCraft != null && this.pendingRequest != null && this.level != null && activeJob != null) {
         Optional<QioFrequencyBridge> bridge = this.resolveBoundFrequency(server);
         if (bridge.isEmpty()) {
            this.failActiveJob(server, activeJob, "mekacrafter.message.no_qio_frequency", List.of());
            this.setActive(false);
         } else if (this.consumeTickEnergy(activeJob, this.executionTicks, this.executionTicksRequired)) {
            this.executionTicks++;
            activeJob.updateState(
               JobState.RUNNING, this.level.getGameTime(), "block.mekacrafter.running", List.of(), this.executionTicks, this.executionTicksRequired
            );
            if (this.executionTicks < this.executionTicksRequired) {
               this.statusMessageKey = "block.mekacrafter.running";
            } else {
               ReservedInputBuffer.CommitResult result = ReservedInputBuffer.commitOutputs(this.plannedCraft, bridge.get());
               if (result.success()) {
                  ItemIdentity completedTarget = this.pendingRequest.target();
                  this.reservedInputs.clear();
                  activeJob.updateState(
                     JobState.COMPLETED,
                     this.level.getGameTime(),
                     "block.mekacrafter.completed",
                     List.of(),
                     this.executionTicksRequired,
                     this.executionTicksRequired
                  );
                  this.notifyRequester(server, activeJob);
                  this.resetToIdle("block.mekacrafter.completed", false);
                  this.trimTerminalJobs();
                  this.startNextQueuedJob();
                  ModLog.info("Machine {} completed craft for {}.", this.worldPosition, completedTarget.itemId());
               } else {
                  this.releaseReservedInputs(bridge.get());
                  this.failActiveJob(server, activeJob, result.messageKey(), result.missing());
               }
            }
         }
      } else {
         this.resetToIdle("block.mekacrafter.idle");
      }
   }

   private boolean consumeTickEnergy(AutoCraftJob activeJob, int progress, int progressTotal) {
      int cost = this.energyContainer.getEnergyPerTick();
      if (cost <= 0L) {
         this.visualUsage = 0L;
         return true;
      } else if (!payEnergy(cost)) {
         this.statusMessageKey = "block.mekacrafter.waiting_energy";
         activeJob.updateState(JobState.RUNNING, this.level.getGameTime(), "block.mekacrafter.waiting_energy", List.of(), progress, progressTotal);
         this.visualUsage = 0L;
         this.setActive(false);
         return false;
      } else {
         this.visualUsage = cost;
         return true;
      }
   }

   private boolean payEnergy(int cost) {
      try (Transaction tx = Transaction.openRoot()) {
         if (energyContainer.extract(cost, tx, AutomationType.INTERNAL) != cost) return false;
         tx.commit();
         return true;
      }
   }

   private int planningProgressTotalTicks() {
      return 0;
   }

   private void resetToIdle(String messageKey) {
      this.resetToIdle(messageKey, false);
   }

   private void resetToIdle(String messageKey, boolean preserveMissing) {
      this.machineState = MekaCrafterMachineState.IDLE;
      this.statusMessageKey = messageKey;
      this.setActive(false);
      this.activeJobId = null;
      this.pendingRequest = null;
      this.plannedCraft = null;
      this.planningTicks = 0;
      this.planningCooldownTicks = 0;
      this.executionTicks = 0;
      this.executionTicksRequired = 0;
      this.executionEnergyTotal = 0L;
      this.planningForExecution = false;
      if (!preserveMissing) {
         this.lastMissingStacks = List.of();
      }

      this.visualUsage = 0L;
      this.markForSave();
   }

   public boolean cancelJob(MinecraftServer server, UUID jobId) {
      AutoCraftJob targetJob = null;

      for (AutoCraftJob job : this.jobs) {
         if (job.jobId().equals(jobId) && !job.state().isTerminal()) {
            targetJob = job;
            break;
         }
      }

      if (targetJob == null) {
         for (AutoCraftJob job : this.jobs) {
            if (job.jobId().equals(jobId) && job.state() == JobState.FAILED) {
               targetJob = job;
               break;
            }
         }
      }

      if (targetJob == null) {
         return false;
      }

      long gameTime = this.level == null ? 0L : this.level.getGameTime();
      UUID rootJobId = targetJob.rootJobId();
      AutoCraftJob notificationJob = targetJob;
      boolean cancelledAny = false;
      boolean cancelsActiveTree = false;
      AutoCraftJob activeJob = this.getActiveJob();
      if (activeJob != null && activeJob.rootJobId().equals(rootJobId)) {
         cancelsActiveTree = true;
      }

      for (AutoCraftJob job : this.jobs) {
         if ((!job.state().isTerminal() || job.state() == JobState.FAILED) && job.rootJobId().equals(rootJobId)) {
            job.updateState(JobState.CANCELLED, gameTime, "mekacrafter.message.job_cancelled", List.of());
            if (!job.intermediateJob()) {
               notificationJob = job;
            }

            cancelledAny = true;
         }
      }

      if (!cancelledAny) {
         return false;
      } else {
         this.lastMissingStacks = List.of();
         if (cancelsActiveTree) {
            this.releaseReservedInputsForCurrentTree(server);
            this.resetToIdle("mekacrafter.message.job_cancelled", true);
            this.trimTerminalJobs();
            this.notifyRequester(server, notificationJob);
            this.startNextQueuedJob();
            return true;
         } else {
            this.statusMessageKey = "mekacrafter.message.job_cancelled";
            this.trimTerminalJobs();
            this.notifyRequester(server, notificationJob);
            this.markForSave();
            return true;
         }
      }
   }

   public boolean clearTerminalJobs() {
      boolean changed = this.jobs.removeIf(job -> job.state().isTerminal());
      if (changed) {
         this.lastMissingStacks = List.of();
         this.cleanupAfterJobMutation();
         this.markForSave();
      }

      return changed;
   }

   public void clearTerminalJobsAndReleaseInputs(MinecraftServer server) {
      if (this.hasTerminalActiveJobContext() && !this.reservedInputs.isEmpty()) {
         ModLog.debug("Machine {} releasing {} reserved inputs on clear.", this.worldPosition, this.reservedInputs.size());
         this.releaseReservedInputsForCurrentTree(server);
      }

      this.clearTerminalJobs();
   }

   public void clearMissingList() {
      this.lastMissingStacks = List.of();
      if (this.machineState == MekaCrafterMachineState.IDLE && this.jobs.isEmpty()) {
         this.statusMessageKey = this.boundFrequency == null ? "block.mekacrafter.no_frequency_bound" : "block.mekacrafter.idle";
      }

      this.markForSave();
   }

   private void startNextQueuedJob() {
      if (!reservedInputs.isEmpty()) return;
      if (this.pendingRequest == null && this.activeJobId == null && !this.jobs.isEmpty()) {
         this.resolveBlockedJobTransitions(this.level == null ? null : this.level.getServer());
         long gameTime = this.level == null ? 0L : this.level.getGameTime();
         if (MachineJobQueue.promoteReadyBlockedJobs(this.jobs, gameTime, "block.mekacrafter.waiting_intermediate", "block.mekacrafter.job_queued")) {
            this.markForSave();
         }

         for (AutoCraftJob job : this.jobs) {
            if (job.state() == JobState.QUEUED && !MachineJobQueue.hasEarlierPreflightWorkInRoot(this.jobs, job.rootJobId(), job.jobId())) {
               this.activeJobId = job.jobId();
               this.pendingRequest = new AutoCraftRequest(job.targetItem(), job.requestedAmount(), job.recipe());
               this.plannedCraft = null;
               this.planningTicks = 0;
               this.planningCooldownTicks = 0;
               this.executionTicks = 0;
               this.executionTicksRequired = 0;
               this.executionEnergyTotal = 0L;
               this.planningForExecution = false;
               this.lastMissingStacks = List.of();
               this.machineState = MekaCrafterMachineState.PLANNING_QUEUED;
               this.statusMessageKey = "block.mekacrafter.planning_started";
               job.updateState(JobState.RUNNING, gameTime, "block.mekacrafter.planning_started", List.of(), 0, this.planningProgressTotalTicks());
               this.markForSave();
               return;
            }
         }

         for (AutoCraftJob job : this.jobs) {
            if (job.state() == JobState.PLANNED && !MachineJobQueue.hasEarlierNonTerminalInRoot(this.jobs, job.rootJobId(), job.jobId())) {
               this.activeJobId = job.jobId();
               this.pendingRequest = new AutoCraftRequest(job.targetItem(), job.requestedAmount(), job.recipe());
               this.plannedCraft = null;
               this.planningTicks = 0;
               this.planningCooldownTicks = 0;
               this.executionTicks = 0;
               this.executionTicksRequired = 0;
               this.executionEnergyTotal = 0L;
               this.planningForExecution = true;
               this.lastMissingStacks = List.of();
               this.machineState = MekaCrafterMachineState.PLANNING_QUEUED;
               this.statusMessageKey = "block.mekacrafter.planning_started";
               job.updateState(JobState.RUNNING, gameTime, "block.mekacrafter.planning_started", List.of(), 0, this.planningProgressTotalTicks());
               this.markForSave();
               return;
            }
         }
      }
   }

   private void resolveBlockedJobTransitions(@Nullable MinecraftServer server) {
      for (AutoCraftJob job : this.jobs) {
         if (job.state() == JobState.BLOCKED && "block.mekacrafter.waiting_intermediate".equals(job.detailMessage())) {
            AutoCraftJob failedDependency = MachineJobQueue.firstEarlierTerminalFailureInRoot(this.jobs, job.rootJobId(), job.jobId());
            if (failedDependency != null) {
               String messageKey = failedDependency.detailMessage().isBlank() ? LangKeys.UNABLE_TO_PLAN : failedDependency.detailMessage();
               AutoCraftJob rootJob = MachineJobQueue.primaryJobForRoot(this.jobs, job.rootJobId());
               List<StackAmount> missing = failedDependency.missingStacks();
               if (rootJob != null) {
                  missing = this.recomputeRootMissingStacks(server, rootJob, missing);
               }

               this.failTree(server, job.rootJobId(), messageKey, missing);
               return;
            }
         }
      }
   }

   private List<AutoCraftJob> queuedJobsBeforeActive() {
      return MachineJobQueue.queuedJobsBefore(this.jobs, this.activeJobId);
   }

   @Nullable
   private AutoCraftJob getActiveJob() {
      if (this.activeJobId == null) {
         return null;
      }

      for (AutoCraftJob job : this.jobs) {
         if (job.jobId().equals(this.activeJobId)) {
            return job;
         }
      }

      return null;
   }

   @Nullable
   private AutoCraftJob getGoalJob() {
      for (AutoCraftJob job : this.jobs) {
         if (!job.state().isTerminal() && !job.intermediateJob()) {
            return job;
         }
      }

      return this.getActiveJob();
   }

   private void failActiveJob(MinecraftServer server, AutoCraftJob job, String messageKey, List<StackAmount> missing) {
      this.failActiveJob(server, job, messageKey, missing, true);
   }

   private void failActiveJob(MinecraftServer server, AutoCraftJob job, String messageKey, List<StackAmount> missing, boolean recomputeMissing) {
      if (!this.reservedInputs.isEmpty()) {
         this.resolveBoundFrequency(server).ifPresent(this::releaseReservedInputs);
      }

      if (recomputeMissing && this.shouldRecomputeMissingStacks(messageKey)) {
         AutoCraftJob rootJob = MachineJobQueue.primaryJobForRoot(this.jobs, job.rootJobId());
         if (rootJob != null) {
            missing = this.recomputeRootMissingStacks(server, rootJob, missing);
         }
      }

      List<StackAmount> dedupedMissing = MachineJobQueue.consolidateMissing(missing);
      this.lastMissingStacks = List.copyOf(dedupedMissing);
      this.machineState = MekaCrafterMachineState.ERROR;
      this.statusMessageKey = messageKey;
      job.updateState(JobState.FAILED, this.level == null ? 0L : this.level.getGameTime(), messageKey, dedupedMissing);
      this.notifyRequester(server, job);
      if (this.shouldDiscardFailedTree(messageKey, dedupedMissing)) {
         this.removeJobsForRoot(job.rootJobId());
         this.resetToIdle(this.jobs.isEmpty() ? "block.mekacrafter.idle" : this.statusMessageKey, true);
         this.startNextQueuedJob();
      } else {
         this.trimTerminalJobs();
         this.resetToIdle(messageKey, true);
      }
   }

   private boolean failTree(@Nullable MinecraftServer server, UUID rootJobId, String messageKey, List<StackAmount> missing) {
      AutoCraftJob notificationJob = MachineJobQueue.primaryJobForRoot(this.jobs, rootJobId);
      if (notificationJob == null) {
         return false;
      }

      long gameTime = this.level == null ? 0L : this.level.getGameTime();
      AutoCraftJob activeJob = this.getActiveJob();
      boolean activeTree = activeJob != null && activeJob.rootJobId().equals(rootJobId);
      boolean changed = false;

      for (AutoCraftJob job : this.jobs) {
         if (!job.state().isTerminal() && job.rootJobId().equals(rootJobId)) {
            job.clearPlanningGuards();
            job.updateState(JobState.FAILED, gameTime, messageKey, missing);
            changed = true;
         }
      }

      if (!changed) {
         return false;
      }

      this.lastMissingStacks = List.copyOf(missing);
      this.statusMessageKey = messageKey;
      if (server != null) {
         this.notifyRequester(server, notificationJob);
      }

      if (this.shouldDiscardFailedTree(messageKey, missing)) {
         this.removeJobsForRoot(rootJobId);
         if (activeTree) {
            this.resetToIdle(this.jobs.isEmpty() ? "block.mekacrafter.idle" : this.statusMessageKey, true);
            this.startNextQueuedJob();
         } else {
            this.cleanupAfterJobMutation();
            this.markForSave();
         }

         return true;
      } else {
         this.trimTerminalJobs();
         if (activeTree) {
            if (server != null && !this.reservedInputs.isEmpty()) {
               this.resolveBoundFrequency(server).ifPresent(this::releaseReservedInputs);
            }

            this.resetToIdle(messageKey, true);
         } else {
            this.markForSave();
         }

         return true;
      }
   }

   private List<StackAmount> recomputeRootMissingStacks(@Nullable MinecraftServer server, AutoCraftJob rootJob, List<StackAmount> fallbackMissing) {
      if (server != null && this.level != null) {
         Optional<QioFrequencyBridge> bridge = this.resolveBoundFrequency(server);
         if (bridge.isEmpty()) {
            return fallbackMissing;
         }

         QioInventorySnapshot snapshot = bridge.get().createSnapshot();
         if (!this.reservedInputs.isEmpty()) {
            for (Entry<ItemIdentity, Long> reserved : this.reservedInputs.entrySet()) {
               snapshot.consume(reserved.getKey(), reserved.getValue());
            }
         }

         RecipePlanner planner = new RecipePlanner(this.level, FULL_PLAN_MAX_OPERATIONS, MAIN_THREAD_ESTIMATE_TIME_NANOS);
         List<StackAmount> recomputed = planner.estimateSnapshotAwareMissingMaterials(
            new AutoCraftRequest(rootJob.targetItem(), rootJob.requestedAmount(), rootJob.recipe()), snapshot, MachineJobQueue.queuedJobsBefore(this.jobs, rootJob.jobId())
         );
         return recomputed.isEmpty() ? fallbackMissing : recomputed;
      } else {
         return fallbackMissing;
      }
   }

   private boolean shouldRecomputeMissingStacks(String messageKey) {
      return messageKey.isEmpty()
         || LangKeys.MISSING_MATERIALS.equals(messageKey)
         || LangKeys.NO_RESOLVABLE_VARIANT.equals(messageKey)
         || LangKeys.NO_VALID_RECIPE.equals(messageKey)
         || LangKeys.RECIPE_CYCLE.equals(messageKey)
         || LangKeys.UNABLE_TO_PLAN.equals(messageKey);
   }

   private boolean hasTerminalActiveJobContext() {
      AutoCraftJob activeJob = this.getActiveJob();
      return activeJob != null && activeJob.state().isTerminal();
   }

   private void releaseReservedInputsForCurrentTree(@Nullable MinecraftServer server) {
      if (server != null && !this.reservedInputs.isEmpty()) {
         this.resolveBoundFrequency(server).ifPresent(this::releaseReservedInputs);
      }
   }

   private void cleanupAfterJobMutation() {
      AutoCraftJob activeJob = this.getActiveJob();
      if (activeJob == null && this.activeJobId != null) {
         this.resetToIdle(this.jobs.isEmpty() ? "block.mekacrafter.idle" : this.statusMessageKey, true);
         this.startNextQueuedJob();
      } else {
         if (this.jobs.isEmpty() && this.machineState == MekaCrafterMachineState.IDLE) {
            this.statusMessageKey = "block.mekacrafter.idle";
         }
      }
   }

   private boolean shouldDiscardFailedTree(String messageKey, List<StackAmount> missing) {
      return !missing.isEmpty() && this.shouldRecomputeMissingStacks(messageKey);
   }

   private void removeJobsForRoot(UUID rootJobId) {
      this.jobs.removeIf(job -> job.rootJobId().equals(rootJobId));
   }

   private void notifyRequester(MinecraftServer server, AutoCraftJob job) {
      if (job.state() != JobState.COMPLETED || !job.intermediateJob()) {
         ServerPlayer player = server.getPlayerList().getPlayer(job.requesterId());
         if (player != null) {
            PacketDistributor.sendToPlayer(
               player,
               new S2CJobNotificationPacket(job.targetItem().toStack(1), job.requestedAmount(), job.state(), job.detailMessage(), job.missingStacks()),
               new CustomPacketPayload[0]
            );
         }
      }
   }

   private void trimTerminalJobs() {
      if (this.jobs.size() <= 24) {
         this.markForSave();
      } else {
         for (AutoCraftJob terminal : this.jobs
            .stream()
            .filter(job -> job.state().isTerminal())
            .sorted(Comparator.comparingLong(AutoCraftJob::updatedGameTime))
            .toList()) {
            if (this.jobs.size() <= 24) {
               break;
            }

            this.jobs.remove(terminal);
         }

         this.markForSave();
      }
   }

   private boolean releaseReservedInputs(QioFrequencyBridge bridge) {
      if (!ReservedInputBuffer.release(bridge, reservedInputs)) {
         statusMessageKey = "block.mekacrafter.refund_pending";
         return false;
      }
      nextRefundAttempt = 0;
      reservedInputs.clear();
      markForSave();
      return true;
   }

   private List<StackAmount> flattenReservedInputs() {
      return this.reservedInputs.entrySet().stream().map(entry -> new StackAmount(entry.getKey(), entry.getValue())).toList();
   }

   private Map<String, StackAmount> consolidateMissingMaterials(@NotNull List<StackAmount> candidates) {
      if (candidates.isEmpty()) {
         return Map.of();
      }

      Map<String, StackAmount> consolidated = new LinkedHashMap<>();

      for (StackAmount stack : candidates) {
         String key = stack.dedupeKey();
         StackAmount existing = consolidated.get(key);
         if (existing == null || stack.amount() > existing.amount()) {
            consolidated.put(key, stack);
         }
      }

      if (consolidated.size() < candidates.size()) {
         ModLog.debug(
            "Machine {} consolidated {} candidates into {} unique materials (removed {} duplicates)",
            this.worldPosition,
            candidates.size(),
            consolidated.size(),
            candidates.size() - consolidated.size()
         );
      }

      return consolidated;
   }

   private final Map<String,Integer> rules = new LinkedHashMap<>();

   public int costPerTick() { return energyContainer.getEnergyPerTick(); }

   public long loadScore() {
      return (energyContainer.getAmountAsLong()<costPerTick() ? 1L<<48 : 0L)
         + Math.max(0,executionTicksRequired-executionTicks)
         + jobs.stream().filter(j -> !j.state().isTerminal()).count()*200;
   }

   public List<AutoCraftJob> previewQueue() {
      return jobs.stream().filter(j -> !j.state().isTerminal() && (reservedInputs.isEmpty() || !j.jobId().equals(activeJobId)))
         .map(j -> {
            var copy = new AutoCraftJob(j.jobId(), j.frequencyTarget(), j.requesterId(), j.targetItem(), j.requestedAmount(), j.createdGameTime());
            copy.lockRecipe(j.recipe());
            return copy;
         }).toList();
   }

   public boolean canManage(ServerPlayer player) {
      return player.getUUID().equals(lastConfigurator) || player.level().getServer().getPlayerList().isOp(player.nameAndId());
   }

   public Component updateRule(ServerPlayer p, Terminal.Request request, ItemStack output) {
      if (!canManage(p))
         return Component.translatable("mekacrafter.terminal.denied");
      if (request.op()==Terminal.Op.REMOVE) {
         if (rules.remove(request.recipe())==null) return Component.translatable("mekacrafter.terminal.invalid");
      }
      else if (rules.size()<16 || rules.containsKey(request.recipe())) rules.put(request.recipe(),request.count());
      else return Component.translatable(LangKeys.QUEUE_FULL);
      markForSave();
      return Component.translatable("mekacrafter.terminal.saved",output.getHoverName());
   }

   public void listRules(List<Terminal.Row> rows) {
      rules.forEach((id,count) -> rows.add(new Terminal.Row("r"+Terminal.key(this)+"|"+id,Component.literal(Terminal.key(this)+" "+id+" < "+Math.ceilDiv(count,2)+" → "+count))));
   }

   private void maintain(ServerLevel level) {
      if (lastConfigurator == null || boundFrequency == null || !boundFrequency.canAccess(lastConfigurator)
            || !reservedInputs.isEmpty() || jobs.stream().anyMatch(j -> !j.state().isTerminal())) return;
      var bridge = resolveBoundFrequency(level.getServer()).orElse(null);
      if (bridge==null || bridge.frequency().getTotalItemCountCapacity()==0) return;
      for (var rule : rules.entrySet()) {
         var id = net.minecraft.resources.Identifier.tryParse(rule.getKey());
         if (id==null || rule.getValue()<=0) continue;
         var holder = level.recipeAccess().byKey(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.RECIPE,id)).orElse(null);
         if (holder==null || !RecipePlanner.supportsAutoCrafting(holder.value())) continue;
         var output = RecipePlanner.resultOf(holder.value());
         if (output.isEmpty()) continue;
         var identity = ItemIdentity.of(output);
         long count = bridge.frequency().getStored(net.neoforged.neoforge.transfer.item.ItemResource.of(output));
         if (count>=Math.ceilDiv(rule.getValue(),2) || Terminal.hasOrder(boundFrequency,identity)) continue;
         if (jobs.size()>=MAX_JOBS) jobs.removeFirst();
         var job = new AutoCraftJob(UUID.randomUUID(),boundFrequency,lastConfigurator,identity,rule.getValue()-count,level.getGameTime());
         job.lockRecipe(rule.getKey());
         // Give subsequent rules a chance even when this item cannot be produced.
         rules.remove(rule.getKey());
         rules.put(rule.getKey(),rule.getValue());
         jobs.add(job);
         markForSave();
         return;
      }
   }

   public record EnqueueResult(boolean accepted, String messageKey) {
   }
}
