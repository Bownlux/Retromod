/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.entity.player;

import it.unimi.dsi.fastutil.ints.IntList;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.player.StackedContents;
import net.minecraft.world.entity.player.StackedItemContents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.PlacementInfo;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeInput;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/** The 1.21.1 {@code StackedContents} calls that 1.21.2 moved to {@code StackedItemContents} with an item output. */
public final class LegacyStackedContents {

    private LegacyStackedContents() {}

    /** Old {@code contents.canCraft(recipe, output)}: whether one craft of the recipe fits. */
    public static boolean canCraft(StackedItemContents contents, Recipe<?> recipe, IntList output) {
        return canCraft(contents, recipe, output, 1);
    }

    /** Old {@code contents.canCraft(recipe, output, amount)}, with the picked items' ids added to {@code output}. */
    public static boolean canCraft(StackedItemContents contents, Recipe<?> recipe, IntList output, int amount) {
        return contents.canCraft(placed(recipe), amount, collect(output));
    }

    /** Old {@code contents.getBiggestCraftableStack(recipe, output)}: as many crafts as fit, with no cap. */
    public static int getBiggestCraftableStack(StackedItemContents contents, RecipeHolder<?> recipe, IntList output) {
        return getBiggestCraftableStack(contents, recipe, Integer.MAX_VALUE, output);
    }

    /** Old {@code contents.getBiggestCraftableStack(recipe, max, output)}. */
    public static int getBiggestCraftableStack(StackedItemContents contents, RecipeHolder<?> recipe, int max, IntList output) {
        return contents.getBiggestCraftableStack(placed(recipe.value()), max, collect(output));
    }

    /** Old {@code StackedContents.getStackingIndex(stack)}: the item's numeric id. */
    public static int getStackingIndex(ItemStack stack) {
        return Item.getId(stack.getItem());
    }

    /** Old {@code StackedContents.fromStackingIndex(index)}: a stack of the item with that id, empty for 0. */
    public static ItemStack fromStackingIndex(int index) {
        return index == 0 ? ItemStack.EMPTY : new ItemStack(Item.byId(index));
    }

    private static StackedContents.Output<Holder<Item>> collect(IntList output) {
        return output == null ? null : item -> output.add(Item.getId(item.value()));
    }

    /**
     * The recipe as the item counter reads it. A game recipe says where its ingredients go; an old mod recipe
     * places nothing, so its own getIngredients list stands in, as the old counter read it, empty slots left out.
     */
    private static Recipe<?> placed(Recipe<?> recipe) {
        List<?> old = oldIngredients(recipe);
        if (old == null) return recipe;
        List<Ingredient> ingredients = new ArrayList<>();
        for (Object entry : old) {
            if (entry instanceof Ingredient ingredient && !ingredient.isEmpty()) ingredients.add(ingredient);
        }
        return new IngredientsOnly(PlacementInfo.create(ingredients));
    }

    /** An old recipe's own getIngredients answer, from the mod's class or interface; null for a game recipe. */
    private static List<?> oldIngredients(Recipe<?> recipe) {
        try {
            Method method = recipe.getClass().getMethod("getIngredients");
            if (method.getDeclaringClass().getName().startsWith("net.minecraft.") || !List.class.isAssignableFrom(method.getReturnType())) {
                return null;
            }
            method.trySetAccessible();
            return (List<?>) method.invoke(recipe);
        } catch (NoSuchMethodException | IllegalAccessException none) {
            return null;
        } catch (InvocationTargetException failure) {
            if (failure.getCause() instanceof RuntimeException runtime) throw runtime;
            if (failure.getCause() instanceof Error error) throw error;
            throw new IllegalStateException(failure.getCause());
        }
    }

    /** A recipe the item counter asks only where its ingredients go; it is never registered or crafted. */
    static final class IngredientsOnly implements Recipe<RecipeInput> {
        private final PlacementInfo placement;

        IngredientsOnly(PlacementInfo placement) {
            this.placement = placement;
        }

        public PlacementInfo placementInfo() {
            return placement;
        }
    }
}
