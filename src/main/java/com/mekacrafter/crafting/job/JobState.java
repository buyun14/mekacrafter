package com.mekacrafter.crafting.job;

import io.netty.buffer.ByteBuf;
import java.util.function.IntFunction;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.ByIdMap;
import net.minecraft.util.ByIdMap.OutOfBoundsStrategy;

public enum JobState {
   QUEUED,
   PLANNED,
   BLOCKED,
   RUNNING,
   COMPLETED,
   FAILED,
   CANCELLED;

   public static final IntFunction<JobState> BY_ID = ByIdMap.continuous(Enum::ordinal, values(), OutOfBoundsStrategy.WRAP);
   public static final StreamCodec<ByteBuf, JobState> STREAM_CODEC = ByteBufCodecs.idMapper(BY_ID, Enum::ordinal);

   public boolean isTerminal() {
      return this == COMPLETED || this == FAILED || this == CANCELLED;
   }
}
