package com.mekacrafter.model;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.HolderLookup.Provider;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import org.jetbrains.annotations.Nullable;

public record StackAmount(ItemIdentity stack, long amount, String displayName, List<ItemIdentity> neededFor) {
   public static final int MAX_NEEDED_FOR = 6;
   public static final Codec<StackAmount> CODEC = RecordCodecBuilder.create(
      instance -> instance.group(
            ItemIdentity.CODEC.fieldOf("stack").forGetter(StackAmount::stack),
            Codec.LONG.fieldOf("amount").forGetter(StackAmount::amount),
            Codec.STRING.optionalFieldOf("display_name", "").forGetter(StackAmount::displayName),
            ItemIdentity.CODEC.listOf().optionalFieldOf("needed_for", List.of()).forGetter(StackAmount::neededFor)
         )
         .apply(instance, StackAmount::new)
   );
   public static final StreamCodec<RegistryFriendlyByteBuf, StackAmount> STREAM_CODEC = StreamCodec.composite(
      ItemIdentity.STREAM_CODEC,
      StackAmount::stack,
      ByteBufCodecs.VAR_LONG,
      StackAmount::amount,
      ByteBufCodecs.STRING_UTF8,
      StackAmount::displayName,
      ItemIdentity.STREAM_CODEC.apply(ByteBufCodecs.list(6)),
      StackAmount::neededFor,
      StackAmount::new
   );

   public StackAmount {
      neededFor = neededFor == null ? List.of() : List.copyOf(neededFor);
   }

   public StackAmount(ItemIdentity stack, long amount) {
      this(stack, amount, "", List.of());
   }

   public StackAmount(ItemIdentity stack, long amount, String displayName) {
      this(stack, amount, displayName, List.of());
   }

   public StackAmount withAmount(long newAmount) {
      return new StackAmount(this.stack, newAmount, this.displayName, this.neededFor);
   }

   public StackAmount mergeNeededFor(List<ItemIdentity> others) {
      if (others.isEmpty()) {
         return this;
      }

      Set<ItemIdentity> merged = new LinkedHashSet<>(this.neededFor);

      for (ItemIdentity other : others) {
         if (merged.size() >= 6) {
            break;
         }

         merged.add(other);
      }

      return merged.size() == this.neededFor.size() ? this : new StackAmount(this.stack, this.amount, this.displayName, new ArrayList<>(merged));
   }

   public CompoundTag save() {
      return this.save(null);
   }

   public CompoundTag save(@Nullable Provider provider) {
      CompoundTag tag = new CompoundTag();
      tag.put("stack", this.stack.save(provider));
      tag.putLong("amount", this.amount);
      if (!this.displayName.isBlank()) {
         tag.putString("display_name", this.displayName);
      }

      if (!this.neededFor.isEmpty()) {
         ListTag list = new ListTag();

         for (ItemIdentity identity : this.neededFor) {
            list.add(identity.save(provider));
         }

         tag.put("needed_for", list);
      }

      return tag;
   }

   public static StackAmount load(CompoundTag tag) {
      return load(tag, null);
   }

   public static StackAmount load(CompoundTag tag, @Nullable Provider provider) {
      List<ItemIdentity> neededFor = new ArrayList<>();
      ListTag list = tag.getListOrEmpty("needed_for");

      for (int i = 0; i < list.size() && i < 6; i++) {
         neededFor.add(ItemIdentity.load(list.getCompoundOrEmpty(i), provider));
      }

      return new StackAmount(ItemIdentity.load(tag.getCompoundOrEmpty("stack"), provider), tag.getLongOr("amount", 0L), tag.getStringOr("display_name", ""), neededFor);
   }

   public void write(RegistryFriendlyByteBuf buffer) {
      STREAM_CODEC.encode(buffer, this);
   }

   public static StackAmount read(RegistryFriendlyByteBuf buffer) {
      return (StackAmount)STREAM_CODEC.decode(buffer);
   }

   public String displayNameOrFallback() {
      return this.displayName.isBlank() ? this.stack.toStack(1).getHoverName().getString() : this.displayName;
   }

   public String dedupeKey() {
      return this.displayName.isBlank() ? this.stack.itemId().toString() : "#" + this.displayName;
   }
}
