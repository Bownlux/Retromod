/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.item.crafting;

import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeInput;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;

/** The {@code Recipe.getRemainingItems} default that 1.21.2 removed, for old recipes and the calls old mods make. */
public final class LegacyRecipeDefaults {

    private LegacyRecipeDefaults() {}

    /** The old default: each slot's crafting remainder, an empty stack where its item leaves nothing. */
    public static NonNullList<ItemStack> remainingItems(RecipeInput input) {
        NonNullList<ItemStack> remaining = NonNullList.withSize(input.size(), ItemStack.EMPTY);
        for (int slot = 0; slot < remaining.size(); slot++) {
            ItemStack stack = input.getItem(slot);
            if (stack.isEmpty()) continue;
            // The game's own crafting rule, asked one slot at a time, so the list keeps the input's slots.
            NonNullList<ItemStack> one = CraftingRecipe.defaultCraftingReminder(CraftingInput.of(1, 1, List.of(stack)));
            if (!one.isEmpty()) remaining.set(slot, one.get(0));
        }
        return remaining;
    }

    /** A recipe's {@code super.getRemainingItems(input)}: the old default, which never asks the recipe again. */
    public static NonNullList<ItemStack> superRemainingItems(Recipe<?> recipe, RecipeInput input) {
        if (input instanceof CraftingInput craftingInput) return CraftingRecipe.defaultCraftingReminder(craftingInput);
        return remainingItems(input);
    }

    /**
     * {@code recipe.getRemainingItems(input)} named through a game recipe type: a crafting recipe's own answer for a
     * crafting input, an old recipe's own method where it has one, else the old default.
     */
    @SuppressWarnings("unchecked")
    public static NonNullList<ItemStack> remainingItems(Recipe<?> recipe, RecipeInput input) {
        if (recipe instanceof CraftingRecipe crafting && input instanceof CraftingInput craftingInput) {
            return crafting.getRemainingItems(craftingInput);
        }
        Method own;
        try {
            own = recipe.getClass().getMethod("getRemainingItems", RecipeInput.class);
        } catch (NoSuchMethodException none) {
            return remainingItems(input);
        }
        try {
            // A recipe class the mod keeps package-private still answers through its own method.
            own.trySetAccessible();
            return (NonNullList<ItemStack>) own.invoke(recipe, input);
        } catch (InvocationTargetException failure) {
            if (failure.getCause() instanceof RuntimeException runtime) throw runtime;
            if (failure.getCause() instanceof Error error) throw error;
            throw new IllegalStateException(failure.getCause());
        } catch (IllegalAccessException hidden) {
            return remainingItems(input);
        }
    }
}
