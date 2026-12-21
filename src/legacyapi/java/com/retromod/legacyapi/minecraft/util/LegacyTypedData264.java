/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.util;

import com.mojang.datafixers.Typed;
import com.mojang.datafixers.types.Type;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Dynamic;

import java.util.function.UnaryOperator;

/** {@code Util.readTypedOrThrow} and {@code Util.writeAndReadTypedOrThrow}, which 26.4 removed; data fixers call them. */
public final class LegacyTypedData264 {

    private LegacyTypedData264() {}

    /** Writes {@code typed} out, lets {@code fix} change the data, and reads it back as {@code type}, keeping what reads. */
    public static <A, B> Typed<B> writeAndReadTypedOrThrow(Typed<A> typed, Type<B> type, UnaryOperator<Dynamic<?>> fix) {
        Dynamic<?> written = typed.write().getOrThrow(message -> new IllegalStateException("Could not write data: " + message));
        return readTypedOrThrow(type, fix.apply(written), true);
    }

    /** Reads {@code data} as {@code type}, failing on any error. */
    public static <T> Typed<T> readTypedOrThrow(Type<T> type, Dynamic<?> data) {
        return readTypedOrThrow(type, data, false);
    }

    /** Reads {@code data} as {@code type}; with {@code partial}, a result that read in part is kept rather than refused. */
    public static <T> Typed<T> readTypedOrThrow(Type<T> type, Dynamic<?> data, boolean partial) {
        return read(type, data, partial);
    }

    // A named type variable for the data, so DataFixerUpper's reader can take it.
    private static <T, D> Typed<T> read(Type<T> type, Dynamic<D> data, boolean partial) {
        var result = type.readTyped(data).map(Pair::getFirst);
        java.util.function.Function<String, IllegalStateException> failure =
                message -> new IllegalStateException("Could not read data as " + type + ": " + message);
        return partial ? result.getPartialOrThrow(failure) : result.getOrThrow(failure);
    }
}
