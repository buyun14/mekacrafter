package com.mekacrafter.crafting.recipe;

import java.util.List;

public record ResolvableIngredient(int slotIndex, long perCraftAmount, boolean hasAlternatives, List<IngredientOption> options) {
}
