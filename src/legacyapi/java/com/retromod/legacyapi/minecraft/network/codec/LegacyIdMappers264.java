/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.network.codec;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.IdMap;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/** {@code ByteBufCodecs.idMapper(IdMap)}, which 26.4 removed for the form that takes the two lookups. */
public final class LegacyIdMappers264 {

    private LegacyIdMappers264() {}

    /** A codec that writes a value's id in the map and reads the value back, failing on an id the map lacks. */
    public static <T> StreamCodec<ByteBuf, T> idMapper(IdMap<T> map) {
        return ByteBufCodecs.idMapper(id -> byIdOrThrow(map, id), map::getIdOrThrow);
    }

    // The map's own byIdOrThrow is a default method the stubs do not list; this is the same check.
    private static <T> T byIdOrThrow(IdMap<T> map, int id) {
        T value = map.byId(id);
        if (value == null) throw new IllegalArgumentException("No value with id " + id);
        return value;
    }
}
