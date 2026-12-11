/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.recipe;

import com.google.gson.JsonObject;
import com.mojang.serialization.MapCodec;
import net.fabricmc.fabric.api.recipe.v1.ingredient.CustomIngredient;
import net.fabricmc.fabric.api.recipe.v1.ingredient.CustomIngredientSerializer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

/** An old custom ingredient serializer, which keeps whichever methods its Fabric API had and gives the host its codecs. */
public interface LegacyIngredientSerializer<T extends CustomIngredient> extends CustomIngredientSerializer<T> {

    // The 1.20.1 shape: JSON and packet buffer reads and writes.
    T read(JsonObject json);

    void write(JsonObject json, T ingredient);

    T read(FriendlyByteBuf buf);

    void write(FriendlyByteBuf buf, T ingredient);

    // The 1.20.5 to 1.21.1 shape, and the packet codec name every Fabric API before 26.1 used.
    MapCodec<T> getCodec(boolean allowEmpty);

    StreamCodec<RegistryFriendlyByteBuf, T> getPacketCodec();

    @Override
    default MapCodec<T> getCodec() {
        return LegacyIngredientCodecs.codec(this);
    }

    @Override
    default StreamCodec<RegistryFriendlyByteBuf, T> getStreamCodec() {
        return LegacyIngredientCodecs.streamCodec(this);
    }
}
