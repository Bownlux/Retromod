/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.crafting;

import com.google.gson.JsonObject;
import java.util.Collection;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Minecraft 1.21.1's {@code Ingredient.TagValue}: one stack of each item in a tag, read when asked. */
public record LegacyNeoTagValue(TagKey<Item> tag) implements LegacyNeoIngredientValue {

    @Override
    public Collection<ItemStack> getItems() {
        // A tag that is not bound yet, or is empty, matches nothing, as the old value did.
        return BuiltInRegistries.ITEM.get(tag)
                .map(items -> items.stream().map(ItemStack::new).toList())
                .orElse(List.of());
    }

    /** {@code {"tag": id}}. */
    @Override
    public JsonObject serialize() {
        JsonObject json = new JsonObject();
        json.addProperty("tag", tag.location().toString());
        return json;
    }
}
