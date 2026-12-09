/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.crafting;

import com.google.gson.JsonObject;
import java.util.Collection;
import net.minecraft.world.item.ItemStack;

/** Minecraft 1.21.1's {@code Ingredient.Value}, a group of stacks an old ingredient matched, which 1.21.2 removed. */
public interface LegacyNeoIngredientValue {

    /** The stacks this value stands for. */
    Collection<ItemStack> getItems();

    /** Forge 1.20.1's JSON form of the value, as Create writes its ingredients. */
    JsonObject serialize();
}
