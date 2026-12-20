package com.mekacrafter.common.content.block;

import com.mekacrafter.common.content.tile.MekaCrafterBlockEntity;
import com.mekacrafter.compat.mekanism.qio.MekanismQioContextResolver;
import com.mekacrafter.compat.mekanism.qio.QioMenuContext;
import com.mekacrafter.util.LangKeys;
import java.util.Optional;
import mekanism.common.block.prefab.BlockTile;
import mekanism.common.content.blocktype.BlockTypeTile;
import mekanism.common.util.WorldUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.NotNull;

public class MekaCrafterBlock extends BlockTile<MekaCrafterBlockEntity, BlockTypeTile<MekaCrafterBlockEntity>> {
   public MekaCrafterBlock(BlockTypeTile<MekaCrafterBlockEntity> type, Properties properties) {
      super(type, properties);
   }

   @NotNull
   protected InteractionResult useItemOn(
      @NotNull ItemStack stack,
      @NotNull BlockState state,
      @NotNull Level level,
      @NotNull BlockPos pos,
      @NotNull Player player,
      @NotNull InteractionHand hand,
      @NotNull BlockHitResult hit
   ) {
      if (!stack.isEmpty() && MekanismQioContextResolver.isQioFrequencyItem(stack)) {
         if (level.isClientSide()) {
            return InteractionResult.SUCCESS;
         }

         MekaCrafterBlockEntity tile = (MekaCrafterBlockEntity)WorldUtils.getTileEntity(MekaCrafterBlockEntity.class, level, pos);
         if (tile != null && player instanceof ServerPlayer serverPlayer) {
            Optional<QioMenuContext> context = MekanismQioContextResolver.resolvePortableDashboardContext(stack);
            if (context.isPresent()) {
               if (!tile.canRebind(player) || !context.get().frequencyTarget().canAccess(player.getUUID())) {
                  serverPlayer.sendSystemMessage(LangKeys.translate("block.mekacrafter.bind_denied"), true);
                  return InteractionResult.FAIL;
               }
               tile.bindToPlayerFrequency(serverPlayer, context.get().frequencyTarget());
               serverPlayer.sendSystemMessage(LangKeys.translate("block.mekacrafter.bound_frequency", context.get().frequencyTarget().name()), true);
               return InteractionResult.SUCCESS;
            }

            serverPlayer.sendSystemMessage(LangKeys.translate(LangKeys.NO_QIO_FREQUENCY), true);
            return InteractionResult.FAIL;
         }
      }

      return super.useItemOn(stack, state, level, pos, player, hand, hit);
   }
}
