/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.recipe;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.MapCodec;
import java.util.List;
import net.fabricmc.fabric.api.recipe.v1.ingredient.CustomIngredient;
import net.fabricmc.fabric.api.recipe.v1.ingredient.CustomIngredientSerializer;
import net.fabricmc.fabric.api.recipe.v1.ingredient.DefaultCustomIngredients;
import net.minecraft.core.Holder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;

/** Old calls on custom ingredients and their serializers, answered through the 26.x methods. */
public final class LegacyIngredientCalls {

    private LegacyIngredientCalls() {}

    /** {@code ingredient.getMatchingStacks()}: one stack of each item the ingredient lists. */
    public static List<ItemStack> matchingStacks(CustomIngredient ingredient) {
        return ingredient.items().map(ItemStack::new).toList();
    }

    /** {@code ingredient.getMatchingItems()}, the 1.21.2 and 1.21.3 list form. */
    public static List<Holder<Item>> matchingItems(CustomIngredient ingredient) {
        return ingredient.items().toList();
    }

    /** {@code serializer.getCodec(allowEmpty)}: 26.x ingredients are never empty, so the flag no longer matters. */
    public static MapCodec<?> codec(CustomIngredientSerializer<?> serializer, boolean allowEmpty) {
        return serializer.getCodec();
    }

    /** {@code serializer.getCodec(allowEmpty)}, the 1.20.5 form that returned a plain codec. */
    public static Codec<?> plainCodec(CustomIngredientSerializer<?> serializer, boolean allowEmpty) {
        return serializer.getCodec().codec();
    }

    /** {@code serializer.read(json)}, through the serializer's codec. */
    public static CustomIngredient readJson(CustomIngredientSerializer<?> serializer, JsonObject json) {
        return serializer.getCodec().codec().parse(JsonOps.INSTANCE, (JsonElement) json).getOrThrow();
    }

    /** {@code serializer.write(json, ingredient)}, through the serializer's codec. */
    @SuppressWarnings("unchecked")
    public static void writeJson(CustomIngredientSerializer<?> serializer, JsonObject json, CustomIngredient ingredient) {
        Codec<CustomIngredient> codec = (Codec<CustomIngredient>) serializer.getCodec().codec();
        JsonElement written = codec.encodeStart(JsonOps.INSTANCE, ingredient).getOrThrow();
        if (written instanceof JsonObject object) object.entrySet().forEach(field -> json.add(field.getKey(), field.getValue()));
    }

    /** {@code serializer.read(buf)}; the stream codec needs a buffer that knows the registries, as every play packet has. */
    public static CustomIngredient readBuf(CustomIngredientSerializer<?> serializer, FriendlyByteBuf buf) {
        return serializer.getStreamCodec().decode((RegistryFriendlyByteBuf) buf);
    }

    /** {@code serializer.write(buf, ingredient)}. */
    @SuppressWarnings("unchecked")
    public static void writeBuf(CustomIngredientSerializer<?> serializer, FriendlyByteBuf buf, CustomIngredient ingredient) {
        ((CustomIngredientSerializer<CustomIngredient>) serializer).getStreamCodec().encode((RegistryFriendlyByteBuf) buf, ingredient);
    }

    /** {@code DefaultCustomIngredients.nbt(stack, strict)}: the stack's item and components, matched exactly. */
    public static Ingredient nbt(ItemStack stack, boolean strict) {
        return DefaultCustomIngredients.components(stack);
    }

    /** {@code DefaultCustomIngredients.nbt(base, tag, strict)}: the base ingredient with the tag as custom data. */
    public static Ingredient nbt(Ingredient base, CompoundTag tag, boolean strict) {
        return DefaultCustomIngredients.customData(base, tag);
    }
}
