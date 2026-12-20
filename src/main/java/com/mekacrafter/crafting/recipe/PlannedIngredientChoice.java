package com.mekacrafter.crafting.recipe;

import com.mekacrafter.model.ItemIdentity;

public record PlannedIngredientChoice(int slotIndex, ItemIdentity chosenItem, long perCraftAmount, long totalAmount, boolean ingredientHasAlternatives) {
}
