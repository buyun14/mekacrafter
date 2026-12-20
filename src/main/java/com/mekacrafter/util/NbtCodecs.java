package com.mekacrafter.util;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Function;
import net.minecraft.core.HolderLookup.Provider;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

public final class NbtCodecs {
   private NbtCodecs() {
   }

   public static <T> ListTag writeList(List<T> values, Function<T, CompoundTag> writer) {
      ListTag list = new ListTag();

      for (T value : values) {
         list.add((Tag)writer.apply(value));
      }

      return list;
   }

   public static <T> ListTag writeList(List<T> values, @Nullable Provider provider, BiFunction<T, Provider, CompoundTag> writer) {
      ListTag list = new ListTag();

      for (T value : values) {
         list.add((Tag)writer.apply(value, provider));
      }

      return list;
   }

   public static <T> List<T> readCompoundList(CompoundTag tag, String key, Function<CompoundTag, T> reader) {
      List<T> values = new ArrayList<>();
      ListTag list = tag.getListOrEmpty(key);

      for (int i = 0; i < list.size(); i++) {
         values.add(reader.apply(list.getCompoundOrEmpty(i)));
      }

      return values;
   }

   public static <T> List<T> readCompoundList(CompoundTag tag, String key, @Nullable Provider provider, BiFunction<CompoundTag, Provider, T> reader) {
      List<T> values = new ArrayList<>();
      ListTag list = tag.getListOrEmpty(key);

      for (int i = 0; i < list.size(); i++) {
         values.add(reader.apply(list.getCompoundOrEmpty(i), provider));
      }

      return values;
   }
}
