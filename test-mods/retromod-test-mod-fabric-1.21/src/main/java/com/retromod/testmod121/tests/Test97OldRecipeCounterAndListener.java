/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod121.tests;

import com.retromod.testmod121.Test;
import com.retromod.testmod121.TestResult;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.recipe.Ingredient;
import net.minecraft.recipe.Recipe;
import net.minecraft.recipe.RecipeMatcher;
import net.minecraft.recipe.RecipeSerializer;
import net.minecraft.recipe.RecipeType;
import net.minecraft.recipe.input.CraftingRecipeInput;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.collection.DefaultedList;
import net.minecraft.world.World;

import java.util.List;

/**
 * #440: Envelope's mail recipe type calls the 1.21.1 Recipe defaults on itself, counts the sender's items with the
 * old item counter, and listens to a container. 1.21.2 took the defaults off Recipe and moved the counter, and 26.1
 * took listeners off the container.
 */
public final class Test97OldRecipeCounterAndListener implements Test {

    private final MinecraftServer server;

    public Test97OldRecipeCounterAndListener(MinecraftServer server) {
        this.server = server;
    }

    @Override
    public String description() {
        return "#440 an old recipe type's own defaults, the old item counter, and a container listener";
    }

    @Override
    public TestResult run() {
        PaperRecipeType recipe = new PaperRecipe();
        // The recipe type's own calls, as a mod's recipe interface makes them.
        if (recipe.getIngredients().size() != 1) return TestResult.fail("the recipe's own ingredients were not read");
        if (!recipe.getResult(server.getRegistryManager()).isOf(Items.MAP)) return TestResult.fail("the recipe's own result was not read");
        CraftingRecipeInput input = CraftingRecipeInput.create(2, 1, List.of(new ItemStack(Items.MILK_BUCKET), new ItemStack(Items.PAPER)));
        DefaultedList<ItemStack> left = recipe.getRemainder(input);
        if (left.size() != 2 || !left.get(0).isOf(Items.BUCKET) || !left.get(1).isEmpty()) {
            return TestResult.fail("the old default remainders were " + left);
        }
        // The old item counter reads the recipe's own ingredient list.
        RecipeMatcher stocked = new RecipeMatcher();
        stocked.addInput(new ItemStack(Items.PAPER), 64);
        if (!stocked.match(recipe, null)) return TestResult.fail("paper did not fit the paper recipe");
        if (new RecipeMatcher().match(recipe, null)) return TestResult.fail("an empty counter fit the paper recipe");
        // A listener hears the container it was added to change.
        SimpleInventory container = new SimpleInventory(1);
        int[] heard = {0};
        container.addListener(changed -> heard[0]++);
        container.setStack(0, new ItemStack(Items.PAPER));
        return heard[0] == 1 ? TestResult.success() : TestResult.fail("the listener heard " + heard[0] + " changes, not 1");
    }

    /** A mod's own recipe type over Recipe, as Envelope's MailRecipe is. */
    interface PaperRecipeType extends Recipe<CraftingRecipeInput> {}

    /** Turns paper into a map; only its ingredients and result are read here. */
    static final class PaperRecipe implements PaperRecipeType {
        @Override public boolean matches(CraftingRecipeInput input, World world) { return true; }
        @Override public ItemStack craft(CraftingRecipeInput input, RegistryWrapper.WrapperLookup lookup) { return new ItemStack(Items.MAP); }
        @Override public boolean fits(int width, int height) { return true; }
        @Override public ItemStack getResult(RegistryWrapper.WrapperLookup lookup) { return new ItemStack(Items.MAP); }
        @Override public RecipeSerializer<?> getSerializer() { return null; }
        @Override public RecipeType<?> getType() { return null; }

        @Override
        public DefaultedList<Ingredient> getIngredients() {
            DefaultedList<Ingredient> ingredients = DefaultedList.of();
            ingredients.add(Ingredient.ofItems(Items.PAPER));
            return ingredients;
        }
    }
}
