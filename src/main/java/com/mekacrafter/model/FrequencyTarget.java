package com.mekacrafter.model;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Optional;
import java.util.UUID;
import mekanism.api.IFrequency;
import mekanism.api.security.SecurityMode;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import org.jetbrains.annotations.Nullable;

public record FrequencyTarget(String name, SecurityMode security, @Nullable UUID owner) {
   private static final Codec<SecurityMode> SECURITY_CODEC = Codec.STRING.xmap(FrequencyTarget::parseSecurity, Enum::name);
   public static final Codec<FrequencyTarget> CODEC = RecordCodecBuilder.create(
      instance -> instance.group(
            Codec.STRING.fieldOf("name").forGetter(FrequencyTarget::name),
            SECURITY_CODEC.optionalFieldOf("security", SecurityMode.PUBLIC).forGetter(FrequencyTarget::security),
            UUIDUtil.CODEC.optionalFieldOf("owner").forGetter(target -> Optional.ofNullable(target.owner()))
         )
         .apply(instance, (name, security, owner) -> new FrequencyTarget(name, security, (UUID)owner.orElse(null)))
   );
   public static final StreamCodec<FriendlyByteBuf, FrequencyTarget> STREAM_CODEC = StreamCodec.of(
      (buffer, target) -> target.write(buffer), FrequencyTarget::read
   );

   public FrequencyTarget(String name, boolean isPublic, @Nullable UUID owner) {
      this(name, isPublic ? SecurityMode.PUBLIC : SecurityMode.PRIVATE, owner);
   }

   public boolean canAccess(UUID player) {
      return isPublic() || player.equals(owner) || mekanism.common.lib.security.SecurityUtils.get().isTrusted(security, owner, player);
   }

   public static FrequencyTarget of(IFrequency frequency) {
      return new FrequencyTarget(frequency.getName(), frequency.getSecurity(), frequency.getOwner());
   }

   public boolean isPublic() {
      return this.security == SecurityMode.PUBLIC;
   }

   public CompoundTag save() {
      CompoundTag tag = new CompoundTag();
      tag.putString("name", this.name);
      tag.putBoolean("public", this.isPublic());
      tag.putString("security", this.security.name());
      if (this.owner != null) {
         tag.store("owner", net.minecraft.core.UUIDUtil.CODEC, this.owner);
      }

      return tag;
   }

   public static FrequencyTarget load(CompoundTag tag) {
      UUID owner = tag.contains("owner") ? tag.read("owner", net.minecraft.core.UUIDUtil.CODEC).orElseThrow() : null;
      SecurityMode security;
      if (tag.contains("security")) {
         security = parseSecurity(tag.getStringOr("security", ""));
      } else {
         security = tag.getBooleanOr("public", false) ? SecurityMode.PUBLIC : SecurityMode.PRIVATE;
      }

      return new FrequencyTarget(tag.getStringOr("name", ""), security, owner);
   }

   public void write(FriendlyByteBuf buffer) {
      buffer.writeUtf(this.name);
      buffer.writeEnum(this.security);
      buffer.writeBoolean(this.owner != null);
      if (this.owner != null) {
         buffer.writeUUID(this.owner);
      }
   }

   public static FrequencyTarget read(FriendlyByteBuf buffer) {
      String name = buffer.readUtf();
      SecurityMode security = (SecurityMode)buffer.readEnum(SecurityMode.class);
      UUID owner = buffer.readBoolean() ? buffer.readUUID() : null;
      return new FrequencyTarget(name, security, owner);
   }

   private static SecurityMode parseSecurity(String value) {
      for (SecurityMode mode : SecurityMode.values()) {
         if (mode.name().equalsIgnoreCase(value)) {
            return mode;
         }
      }

      return SecurityMode.PUBLIC;
   }
}
