package com.mekacrafter.mixin;

import com.mekacrafter.client.Pinyin;
import mekanism.common.content.qio.SearchQueryParser;
import mekanism.common.content.qio.SearchQueryParser.QueryType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = SearchQueryParser.SearchQuery.class, remap = false)
abstract class SearchMixin {
    @Redirect(method = "test", at = @At(value = "INVOKE", target = "Lmekanism/common/content/qio/SearchQueryParser$QueryType;matches(Lnet/minecraft/world/entity/player/Player;Ljava/lang/String;Lnet/minecraft/world/item/ItemStack;)Z"))
    private boolean matchName(QueryType type, Player player, String key, ItemStack stack) {
        return type.matches(player, key, stack) || type == QueryType.NAME && Pinyin.matches(stack.getHoverName().getString(), key);
    }
}
