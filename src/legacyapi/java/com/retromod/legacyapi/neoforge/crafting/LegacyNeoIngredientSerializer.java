/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.crafting;

import com.google.gson.JsonObject;
import net.minecraft.network.FriendlyByteBuf;

/** Forge 1.20.1's ingredient serializer, which read JSON and a byte buffer, on NeoForge 1.21.11 and newer. */
public interface LegacyNeoIngredientSerializer<T> {

    /** The old network read an old mod implements. */
    T parse(FriendlyByteBuf buffer);

    /** The old JSON read an old mod implements; it gets the whole ingredient object, its type included. */
    T parse(JsonObject json);

    /** The old network write an old mod implements. */
    void write(FriendlyByteBuf buffer, T ingredient);
}
