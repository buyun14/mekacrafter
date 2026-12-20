package com.mekacrafter.model;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Objects;
import net.minecraft.core.HolderLookup.Provider;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

public final class ItemIdentity {
   private static final String NBT_ITEM = "item";
   private static final String NBT_COMPONENTS = "components";
   public static final Codec<ItemIdentity> CODEC = RecordCodecBuilder.create(
      instance -> instance.group(
            Identifier.CODEC.fieldOf("item").forGetter(ItemIdentity::itemId),
            DataComponentPatch.CODEC.optionalFieldOf("components", DataComponentPatch.EMPTY).forGetter(ItemIdentity::components)
         )
         .apply(instance, ItemIdentity::new)
   );
   public static final StreamCodec<RegistryFriendlyByteBuf, ItemIdentity> STREAM_CODEC = StreamCodec.composite(
      Identifier.STREAM_CODEC, ItemIdentity::itemId, DataComponentPatch.STREAM_CODEC, ItemIdentity::components, ItemIdentity::new
   );
   private final Identifier itemId;
   private final DataComponentPatch components;
   private final int hashCode;

   private ItemIdentity(Identifier itemId, @Nullable DataComponentPatch components) {
      this.itemId = itemId;
      this.components = components == null ? DataComponentPatch.EMPTY : components;
      this.hashCode = Objects.hash(this.itemId, this.components);
   }

   public static ItemIdentity of(ItemStack stack) {
      if (stack.isEmpty()) {
         throw new IllegalArgumentException("Cannot build an identity from an empty stack.");
      } else {
         return new ItemIdentity(BuiltInRegistries.ITEM.getKey(stack.getItem()), stack.getComponentsPatch());
      }
   }

   public static ItemIdentity ofItem(ItemStack stack) {
      if (stack.isEmpty()) {
         throw new IllegalArgumentException("Cannot build an identity from an empty stack.");
      } else {
         return new ItemIdentity(BuiltInRegistries.ITEM.getKey(stack.getItem()), DataComponentPatch.EMPTY);
      }
   }

   public static ItemIdentity of(Identifier itemId) {
      return new ItemIdentity(itemId, DataComponentPatch.EMPTY);
   }

   public Item item() {
      return BuiltInRegistries.ITEM.getValue(this.itemId);
   }

   public Identifier itemId() {
      return this.itemId;
   }

   public DataComponentPatch components() {
      return this.components;
   }

   public ItemStack toStack(int count) {
      ItemStack stack = new ItemStack(this.item(), count);
      if (!this.components.isEmpty()) {
         stack.applyComponents(this.components);
      }

      return stack;
   }

   public CompoundTag save() {
      return this.save(null);
   }

   public CompoundTag save(@Nullable Provider provider) {
      CompoundTag tag = new CompoundTag();
      tag.putString("item", this.itemId.toString());
      if (!this.components.isEmpty()) {
         DataComponentPatch.CODEC.encodeStart(ops(provider), this.components).resultOrPartial(error -> {}).ifPresent(encoded -> tag.put("components", encoded));
      }

      return tag;
   }

   public static ItemIdentity load(CompoundTag tag) {
      return load(tag, null);
   }

   public static ItemIdentity load(CompoundTag tag, @Nullable Provider provider) {
      Identifier itemId = Identifier.parse(tag.getStringOr("item", ""));
      DataComponentPatch components = DataComponentPatch.EMPTY;
      if (tag.contains("components")) {
         components = DataComponentPatch.CODEC
            .parse(ops(provider), tag.getCompoundOrEmpty("components"))
            .resultOrPartial(error -> {})
            .orElse(DataComponentPatch.EMPTY);
      }

      return new ItemIdentity(itemId, components);
   }

   private static DynamicOps<Tag> ops(@Nullable Provider provider) {
      return (DynamicOps<Tag>)(provider == null ? NbtOps.INSTANCE : provider.createSerializationContext(NbtOps.INSTANCE));
   }

   public void write(RegistryFriendlyByteBuf buffer) {
      STREAM_CODEC.encode(buffer, this);
   }

   public static ItemIdentity read(RegistryFriendlyByteBuf buffer) {
      return (ItemIdentity)STREAM_CODEC.decode(buffer);
   }

   @Override
   public boolean equals(Object obj) {
      if (this == obj) {
         return true;
      } else {
         return !(obj instanceof ItemIdentity other) ? false : this.itemId.equals(other.itemId) && this.components.equals(other.components);
      }
   }

   @Override
   public int hashCode() {
      return this.hashCode;
   }

   @Override
   public String toString() {
      return this.itemId.toString();
   }
}
