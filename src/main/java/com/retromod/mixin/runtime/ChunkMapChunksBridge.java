/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin.runtime;

import com.retromod.shim.common.embedded.LegacyLog;

import java.lang.reflect.Field;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/** Lists a chunk map's loaded chunk holders, which {@code ChunkMap.getChunks()} returned until Minecraft removed it. */
public final class ChunkMapChunksBridge {
    private ChunkMapChunksBridge() {}

    /** A read-only view of the holders in the map's {@code visibleChunkMap}, the same collection the old method wrapped. */
    public static Object chunks(Object chunkMap) {
        try {
            Object holders = visibleChunkMap(chunkMap);
            Object values = holders.getClass().getMethod("values").invoke(holders);
            return Collections.unmodifiableCollection((Collection<?>) values);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            // An empty list lets the caller's loop finish instead of stopping the server.
            LegacyLog.warnOnce("ChunkMapChunksBridge.chunks", "Could not list the loaded chunks (" + failure
                    + "), so a mod that calls ChunkMap.getChunks() sees none.");
            return List.of();
        }
    }

    private static Object visibleChunkMap(Object chunkMap) throws ReflectiveOperationException {
        for (Class<?> type = chunkMap.getClass(); type != null; type = type.getSuperclass()) {
            try {
                Field field = type.getDeclaredField("visibleChunkMap");
                field.setAccessible(true);
                return field.get(chunkMap);
            } catch (NoSuchFieldException next) {
                // A subclass keeps the field on ChunkMap itself.
            }
        }
        throw new NoSuchFieldException("ChunkMap.visibleChunkMap");
    }
}
