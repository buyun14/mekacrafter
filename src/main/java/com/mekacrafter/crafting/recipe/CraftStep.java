package com.mekacrafter.crafting.recipe;

import com.mekacrafter.model.ItemIdentity;
import com.mekacrafter.model.StackAmount;
import java.util.List;
import net.minecraft.resources.Identifier;

public record CraftStep(
   Identifier recipeId,
   ItemIdentity output,
   int outputPerCraft,
   long craftCount,
   List<PlannedIngredientChoice> ingredients,
   List<StackAmount> remainingItems
) {
}
