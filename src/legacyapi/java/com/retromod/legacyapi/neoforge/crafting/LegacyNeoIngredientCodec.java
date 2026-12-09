/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.crafting;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.MapLike;
import com.mojang.serialization.RecordBuilder;
import com.retromod.shim.common.embedded.LegacyLog;
import java.util.Map;
import java.util.stream.Stream;
import net.neoforged.neoforge.common.crafting.ICustomIngredient;

/** Reads and writes an old Forge ingredient's data for NeoForge through its old serializer's JSON read and toJson. */
final class LegacyNeoIngredientCodec extends MapCodec<ICustomIngredient> {

    private static final String TYPE = "type";
    static final String NEOFORGE_TYPE = "neoforge:ingredient_type";

    private final LegacyNeoIngredientSerializer<Object> serializer;

    LegacyNeoIngredientCodec(LegacyNeoIngredientSerializer<Object> serializer) {
        this.serializer = serializer;
    }

    @Override
    public <O> Stream<O> keys(DynamicOps<O> ops) {
        return Stream.empty();
    }

    @Override
    public <O> DataResult<ICustomIngredient> decode(DynamicOps<O> ops, MapLike<O> input) {
        JsonElement json = ops.convertTo(JsonOps.INSTANCE, ops.createMap(input.entries()));
        if (!(json instanceof JsonObject object)) {
            return DataResult.error(() -> "The old ingredient serializer " + name() + " reads a JSON object, not " + json);
        }
        // The old read got its type under "type", where NeoForge keeps its own key.
        JsonObject old = object.deepCopy();
        JsonElement type = old.remove(NEOFORGE_TYPE);
        if (type != null && !old.has(TYPE)) old.add(TYPE, type);
        try {
            Object ingredient = serializer.parse(old);
            if (ingredient instanceof ICustomIngredient custom) return DataResult.success(custom);
            return DataResult.error(() -> "The old ingredient serializer " + name() + " read " + ingredient
                    + ", which is not one of its own ingredients");
        } catch (RuntimeException | LinkageError failure) {
            // A read that throws, also on an API this host removed, becomes a read error rather than an exception.
            LegacyLog.warnOnce("neoforge ingredient read " + name(), "Retromod returned a read error for the old"
                    + " ingredient serializer " + name() + ": its JSON read threw " + failure);
            return DataResult.error(() -> "The old ingredient serializer " + name() + " threw " + failure);
        }
    }

    @Override
    public <O> RecordBuilder<O> encode(ICustomIngredient ingredient, DynamicOps<O> ops, RecordBuilder<O> prefix) {
        JsonElement json;
        try {
            json = ingredient instanceof LegacyNeoCustomIngredient old ? old.toJson() : null;
        } catch (RuntimeException | LinkageError failure) {
            return prefix.withErrorsFrom(DataResult.error(() -> "The old toJson of " + ingredient.getClass().getName()
                    + " threw " + failure));
        }
        if (!(json instanceof JsonObject object)) {
            return prefix.withErrorsFrom(DataResult.error(() -> ingredient.getClass().getName()
                    + " has no old toJson that writes an object"));
        }
        // NeoForge's dispatch writes the type key itself.
        for (Map.Entry<String, JsonElement> field : object.entrySet()) {
            if (field.getKey().equals(TYPE) || field.getKey().equals(NEOFORGE_TYPE)) continue;
            prefix.add(field.getKey(), JsonOps.INSTANCE.convertTo(ops, field.getValue()));
        }
        return prefix;
    }

    private String name() {
        return serializer.getClass().getName();
    }

    @Override
    public String toString() {
        return "LegacyNeoIngredientCodec[" + name() + "]";
    }
}
