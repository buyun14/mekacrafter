package com.mekacrafter.crafting.job;

import com.mekacrafter.model.FrequencyTarget;
import com.mekacrafter.model.ItemIdentity;
import com.mekacrafter.model.StackAmount;
import com.mekacrafter.util.NbtCodecs;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.HolderLookup.Provider;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import org.jetbrains.annotations.Nullable;

public final class AutoCraftJob {
   public static final StreamCodec<RegistryFriendlyByteBuf, AutoCraftJob> STREAM_CODEC = StreamCodec.of((buffer, job) -> job.write(buffer), AutoCraftJob::read);
   private final UUID jobId;
   private final FrequencyTarget frequencyTarget;
   private final UUID requesterId;
   private final UUID rootJobId;
   private final ItemIdentity targetItem;
   private final long requestedAmount;
   private final long createdGameTime;
   private JobState state;
   private long updatedGameTime;
   private String detailMessage;
   private List<StackAmount> missingStacks;
   private int progressUnits;
   private int progressTotalUnits;
   private final boolean intermediateJob;
   private int retryCount;
   private String lastDecompositionSignature;

   public AutoCraftJob(UUID jobId, FrequencyTarget frequencyTarget, UUID requesterId, ItemIdentity targetItem, long requestedAmount, long createdGameTime) {
      this(jobId, frequencyTarget, requesterId, jobId, targetItem, requestedAmount, createdGameTime, false);
   }

   public AutoCraftJob(
      UUID jobId,
      FrequencyTarget frequencyTarget,
      UUID requesterId,
      ItemIdentity targetItem,
      long requestedAmount,
      long createdGameTime,
      boolean intermediateJob
   ) {
      this(jobId, frequencyTarget, requesterId, jobId, targetItem, requestedAmount, createdGameTime, intermediateJob);
   }

   public AutoCraftJob(
      UUID jobId,
      FrequencyTarget frequencyTarget,
      UUID requesterId,
      UUID rootJobId,
      ItemIdentity targetItem,
      long requestedAmount,
      long createdGameTime,
      boolean intermediateJob
   ) {
      this.jobId = jobId;
      this.frequencyTarget = frequencyTarget;
      this.requesterId = requesterId;
      this.rootJobId = rootJobId;
      this.targetItem = targetItem;
      this.requestedAmount = requestedAmount;
      this.createdGameTime = createdGameTime;
      this.updatedGameTime = createdGameTime;
      this.state = JobState.QUEUED;
      this.detailMessage = "";
      this.missingStacks = new ArrayList<>();
      this.intermediateJob = intermediateJob;
      this.retryCount = 0;
      this.lastDecompositionSignature = "";
   }

   private String recipe = "";
   public String recipe() { return recipe; }
   public void lockRecipe(String id) { this.recipe = id; }

   public UUID jobId() {
      return this.jobId;
   }

   public FrequencyTarget frequencyTarget() {
      return this.frequencyTarget;
   }

   public UUID requesterId() {
      return this.requesterId;
   }

   public UUID rootJobId() {
      return this.rootJobId;
   }

   public ItemIdentity targetItem() {
      return this.targetItem;
   }

   public long requestedAmount() {
      return this.requestedAmount;
   }

   public long createdGameTime() {
      return this.createdGameTime;
   }

   public JobState state() {
      return this.state;
   }

   public long updatedGameTime() {
      return this.updatedGameTime;
   }

   public String detailMessage() {
      return this.detailMessage;
   }

   public List<StackAmount> missingStacks() {
      return List.copyOf(this.missingStacks);
   }

   public int progressUnits() {
      return this.progressUnits;
   }

   public int progressTotalUnits() {
      return this.progressTotalUnits;
   }

   public boolean hasProgress() {
      return this.progressTotalUnits > 0;
   }

   public boolean intermediateJob() {
      return this.intermediateJob;
   }

   public int retryCount() {
      return this.retryCount;
   }

   public String lastDecompositionSignature() {
      return this.lastDecompositionSignature;
   }

   public void incrementRetryCount(long gameTime) {
      this.retryCount++;
      this.updatedGameTime = gameTime;
   }

   public void rememberDecompositionSignature(String signature, long gameTime) {
      this.lastDecompositionSignature = signature == null ? "" : signature;
      this.updatedGameTime = gameTime;
   }

   public void clearPlanningGuards() {
      this.retryCount = 0;
      this.lastDecompositionSignature = "";
   }

   public void updateState(JobState state, long gameTime, String detailMessage, List<StackAmount> missingStacks) {
      this.updateState(state, gameTime, detailMessage, missingStacks, 0, 0);
   }

   public void updateState(JobState state, long gameTime, String detailMessage, List<StackAmount> missingStacks, int progressUnits, int progressTotalUnits) {
      this.state = state;
      this.updatedGameTime = gameTime;
      this.detailMessage = detailMessage == null ? "" : detailMessage;
      this.missingStacks = new ArrayList<>(missingStacks);
      this.progressUnits = Math.max(0, progressUnits);
      this.progressTotalUnits = Math.max(0, progressTotalUnits);
   }

   public CompoundTag save() {
      return this.save(null);
   }

   public CompoundTag save(@Nullable Provider provider) {
      CompoundTag tag = new CompoundTag();
      tag.store("jobId", net.minecraft.core.UUIDUtil.CODEC, this.jobId);
      tag.put("frequency", this.frequencyTarget.save());
      tag.store("requester", net.minecraft.core.UUIDUtil.CODEC, this.requesterId);
      tag.store("rootJobId", net.minecraft.core.UUIDUtil.CODEC, this.rootJobId);
      tag.put("target", this.targetItem.save(provider));
      tag.putString("recipe", recipe);
      tag.putLong("amount", this.requestedAmount);
      tag.putLong("created", this.createdGameTime);
      tag.putLong("updated", this.updatedGameTime);
      tag.putString("state", this.state.name());
      tag.putString("detail", this.detailMessage);
      tag.put("missing", NbtCodecs.writeList(this.missingStacks, provider, StackAmount::save));
      tag.putInt("progressUnits", this.progressUnits);
      tag.putInt("progressTotalUnits", this.progressTotalUnits);
      tag.putBoolean("intermediateJob", this.intermediateJob);
      tag.putInt("retryCount", this.retryCount);
      tag.putString("lastDecompositionSignature", this.lastDecompositionSignature);
      return tag;
   }

   public static AutoCraftJob load(CompoundTag tag) {
      return load(tag, null);
   }

   public static AutoCraftJob load(CompoundTag tag, @Nullable Provider provider) {
      AutoCraftJob job = new AutoCraftJob(
         tag.read("jobId", net.minecraft.core.UUIDUtil.CODEC).orElseThrow(),
         FrequencyTarget.load(tag.getCompoundOrEmpty("frequency")),
         tag.read("requester", net.minecraft.core.UUIDUtil.CODEC).orElseThrow(),
         tag.contains("rootJobId") ? tag.read("rootJobId", net.minecraft.core.UUIDUtil.CODEC).orElseThrow() : tag.read("jobId", net.minecraft.core.UUIDUtil.CODEC).orElseThrow(),
         ItemIdentity.load(tag.getCompoundOrEmpty("target"), provider),
         tag.getLongOr("amount", 0L),
         tag.getLongOr("created", 0L),
         tag.getBooleanOr("intermediateJob", false)
      );
      job.updatedGameTime = tag.getLongOr("updated", 0L);
      job.recipe = tag.getStringOr("recipe", "");
      job.state = JobState.valueOf(tag.getStringOr("state", ""));
      job.detailMessage = tag.getStringOr("detail", "");
      job.missingStacks = NbtCodecs.readCompoundList(tag, "missing", provider, StackAmount::load);
      job.progressUnits = tag.getIntOr("progressUnits", 0);
      job.progressTotalUnits = tag.getIntOr("progressTotalUnits", 0);
      job.retryCount = tag.getIntOr("retryCount", 0);
      job.lastDecompositionSignature = tag.getStringOr("lastDecompositionSignature", "");
      return job;
   }

   public void write(RegistryFriendlyByteBuf buffer) {
      buffer.writeUtf(recipe);
      buffer.writeUUID(this.jobId);
      this.frequencyTarget.write(buffer);
      buffer.writeUUID(this.requesterId);
      buffer.writeUUID(this.rootJobId);
      this.targetItem.write(buffer);
      buffer.writeVarLong(this.requestedAmount);
      buffer.writeVarLong(this.createdGameTime);
      buffer.writeVarLong(this.updatedGameTime);
      buffer.writeEnum(this.state);
      buffer.writeUtf(this.detailMessage);
      StackAmount.STREAM_CODEC.apply(net.minecraft.network.codec.ByteBufCodecs.list(8192)).encode(buffer, this.missingStacks);
      buffer.writeVarInt(this.progressUnits);
      buffer.writeVarInt(this.progressTotalUnits);
      buffer.writeBoolean(this.intermediateJob);
      buffer.writeVarInt(this.retryCount);
      buffer.writeUtf(this.lastDecompositionSignature);
   }

   public static AutoCraftJob read(RegistryFriendlyByteBuf buffer) {
      String recipe = buffer.readUtf();
      UUID jobId = buffer.readUUID();
      FrequencyTarget frequencyTarget = FrequencyTarget.read(buffer);
      UUID requesterId = buffer.readUUID();
      UUID rootJobId = buffer.readUUID();
      ItemIdentity targetItem = ItemIdentity.read(buffer);
      long requestedAmount = buffer.readVarLong();
      long createdGameTime = buffer.readVarLong();
      long updatedGameTime = buffer.readVarLong();
      JobState state = (JobState)buffer.readEnum(JobState.class);
      String detailMessage = buffer.readUtf();
      List<StackAmount> missingStacks = StackAmount.STREAM_CODEC.apply(net.minecraft.network.codec.ByteBufCodecs.list(8192)).decode(buffer);
      int progressUnits = buffer.readVarInt();
      int progressTotalUnits = buffer.readVarInt();
      boolean intermediateJob = buffer.readBoolean();
      int retryCount = buffer.readVarInt();
      String lastDecompositionSignature = buffer.readUtf();
      AutoCraftJob job = new AutoCraftJob(jobId, frequencyTarget, requesterId, rootJobId, targetItem, requestedAmount, createdGameTime, intermediateJob);
      job.recipe = recipe;
      job.updatedGameTime = updatedGameTime;
      job.state = state;
      job.detailMessage = detailMessage;
      job.missingStacks = missingStacks;
      job.progressUnits = progressUnits;
      job.progressTotalUnits = progressTotalUnits;
      job.retryCount = retryCount;
      job.lastDecompositionSignature = lastDecompositionSignature;
      return job;
   }
}
