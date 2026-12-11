/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.recipe;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.MapLike;
import com.mojang.serialization.RecordBuilder;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Map;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.recipe.v1.ingredient.CustomIngredient;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

/** The host codecs of an old ingredient serializer, built from the codec it has or from its 1.20.1 JSON and buffer methods. */
public final class LegacyIngredientCodecs {

    private LegacyIngredientCodecs() {}

    /** The map codec: 1.20.5 to 1.21.1 serializers have one that refuses empty ingredients, 1.20.1 ones read JSON. */
    public static <T extends CustomIngredient> MapCodec<T> codec(LegacyIngredientSerializer<T> serializer) {
        if (implemented(serializer, "getCodec", boolean.class)) return serializer.getCodec(false);
        return new JsonMapCodec<>(serializer);
    }

    /** The stream codec: a serializer's own packet codec, or its 1.20.1 buffer methods. */
    public static <T extends CustomIngredient> StreamCodec<RegistryFriendlyByteBuf, T> streamCodec(
            LegacyIngredientSerializer<T> serializer) {
        if (implemented(serializer, "getPacketCodec")) return serializer.getPacketCodec();
        return StreamCodec.of((buf, ingredient) -> serializer.write(buf, ingredient), buf -> serializer.read(buf));
    }

    /** Whether the serializer's class has its own body for the method, rather than the bridge's abstract one. */
    private static boolean implemented(Object serializer, String name, Class<?>... parameters) {
        try {
            Method method = serializer.getClass().getMethod(name, parameters);
            return !Modifier.isAbstract(method.getModifiers());
        } catch (NoSuchMethodException absent) {
            return false;
        }
    }

    /** A map codec over the old JSON methods: every field of the ingredient's object goes through JSON. */
    static final class JsonMapCodec<T extends CustomIngredient> extends MapCodec<T> {

        private final LegacyIngredientSerializer<T> serializer;

        JsonMapCodec(LegacyIngredientSerializer<T> serializer) {
            this.serializer = serializer;
        }

        @Override
        public <O> Stream<O> keys(DynamicOps<O> ops) {
            return Stream.empty();
        }

        @Override
        public <O> DataResult<T> decode(DynamicOps<O> ops, MapLike<O> input) {
            JsonObject json = new JsonObject();
            input.entries().forEach(entry -> addField(ops, json, entry));
            try {
                return DataResult.success(serializer.read(json));
            } catch (RuntimeException failure) {
                return DataResult.error(() -> "Old custom ingredient " + serializer.getClass().getName()
                        + " could not read " + json + ": " + failure);
            }
        }

        @Override
        public <O> RecordBuilder<O> encode(T ingredient, DynamicOps<O> ops, RecordBuilder<O> prefix) {
            JsonObject json = new JsonObject();
            serializer.write(json, ingredient);
            for (Map.Entry<String, JsonElement> field : json.entrySet()) {
                prefix.add(field.getKey(), JsonOps.INSTANCE.convertTo(ops, field.getValue()));
            }
            return prefix;
        }

        private static <O> void addField(DynamicOps<O> ops, JsonObject json, Pair<O, O> entry) {
            ops.getStringValue(entry.getFirst()).result()
                    .ifPresent(key -> json.add(key, ops.convertTo(JsonOps.INSTANCE, entry.getSecond())));
        }
    }
}
