package com.mekacrafter.common.content.blocktype;

import com.mekacrafter.common.config.MekaCrafterConfig;
import com.mekacrafter.common.content.tile.MekaCrafterBlockEntity;
import com.mekacrafter.common.registration.ModBlockEntities;
import com.mekacrafter.common.registration.ModMenus;
import mekanism.api.text.ILangEntry;
import mekanism.common.block.attribute.AttributeStateFacing;
import mekanism.common.block.attribute.Attributes;
import mekanism.common.content.blocktype.BlockTypeTile;
import mekanism.common.content.blocktype.BlockTypeTile.BlockTileBuilder;

public final class MekaCrafterBlockTypes {
   private static final ILangEntry DESCRIPTION = () -> "description.mekacrafter.mekacrafter";
   public static final BlockTypeTile<MekaCrafterBlockEntity> MEKACRAFTER = BlockTileBuilder.createBlock(
               () -> ModBlockEntities.MEKACRAFTER, DESCRIPTION
            )
            .withGui(() -> ModMenus.MEKACRAFTER)
            .with(new AttributeStateFacing(), Attributes.ACTIVE_LIGHT)
            .withEnergyUsage(() -> (int) MekaCrafterConfig.energyUsagePerTick(),
               () -> (int) Math.min(Integer.MAX_VALUE, MekaCrafterConfig.energyStorage() / MekaCrafterConfig.energyUsagePerTick()))
            .with(new mekanism.common.block.attribute.AttributeUpgradeSupport(net.minecraft.tags.TagKey.create(
               mekanism.api.MekanismRegistries.Keys.UPGRADES, net.minecraft.resources.Identifier.parse("mekacrafter:energy_only"))))
            .build();

   private MekaCrafterBlockTypes() {
   }
}
