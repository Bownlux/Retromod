/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.commands;

import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.MapLike;
import com.mojang.serialization.RecordBuilder;

import java.util.stream.Stream;

/** The data codec of a rebuilt command piece: old arguments and requirements were never data, so it reads and writes nothing. */
public final class LegacyNoDataCodec<A> extends MapCodec<A> {

    private static final LegacyNoDataCodec<?> INSTANCE = new LegacyNoDataCodec<>();

    private LegacyNoDataCodec() {}

    @SuppressWarnings("unchecked")
    public static <A> MapCodec<A> instance() {
        return (MapCodec<A>) INSTANCE;
    }

    @Override
    public <T> Stream<T> keys(DynamicOps<T> ops) {
        return Stream.empty();
    }

    @Override
    public <T> DataResult<A> decode(DynamicOps<T> ops, MapLike<T> input) {
        return DataResult.error(() -> "Retromod's rebuilt command arguments and requirements cannot be read from data");
    }

    @Override
    public <T> RecordBuilder<T> encode(A input, DynamicOps<T> ops, RecordBuilder<T> prefix) {
        return prefix;
    }
}
