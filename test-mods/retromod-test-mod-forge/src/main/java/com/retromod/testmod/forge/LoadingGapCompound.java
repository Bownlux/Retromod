/*
 * Retromod Test Mod (Forge)
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.forge;

import java.util.List;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraftforge.common.crafting.CompoundIngredient;

/** Farmer's Delight's anonymous CompoundIngredient, in its own class, which loads only where the host has one. */
final class LoadingGapCompound {

    private LoadingGapCompound() {}

    static String matches() {
        // Typed as the compound, which is not an Ingredient where NeoForge made Ingredient final.
        CompoundIngredient both = new CompoundIngredient(List.of(Ingredient.of(Items.APPLE), Ingredient.of(Items.CARROT))) {
        };
        boolean matches = both.test(new ItemStack(Items.APPLE)) && both.test(new ItemStack(Items.CARROT))
                && !both.test(new ItemStack(Items.STONE));
        return matches ? "success" : "fail: wrong matches";
    }
}
