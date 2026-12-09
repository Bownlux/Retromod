/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.crafting;

import com.google.gson.JsonObject;
import java.util.Collection;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;

/** Minecraft 1.21.1's {@code Ingredient.ItemValue}: one stack. */
public record LegacyNeoItemValue(ItemStack item) implements LegacyNeoIngredientValue {

    @Override
    public Collection<ItemStack> getItems() {
        return List.of(item);
    }

    /** {@code {"item": id}}. */
    @Override
    public JsonObject serialize() {
        JsonObject json = new JsonObject();
        json.addProperty("item", BuiltInRegistries.ITEM.getKey(item.getItem()).toString());
        return json;
    }
}
