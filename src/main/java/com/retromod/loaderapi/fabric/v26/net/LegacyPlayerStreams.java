/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.net;

import com.retromod.loaderapi.fabric.v26.HostLink.Member;

import java.util.Collection;
import java.util.stream.Stream;

/** The old networking v0 {@code PlayerStream} on 26.x, as streams over Fabric API's {@code PlayerLookup}. */
public final class LegacyPlayerStreams {

    private static final String LOOKUP = HostNet.FABRIC + "networking/v1/PlayerLookup";
    private static final String COLLECTION = ")Ljava/util/Collection;";
    private static final String LEVEL = "L" + HostNet.SERVER_LEVEL + ";";
    static final Member ALL = Member.staticMethod(LOOKUP, "all",
            "(L" + HostNet.MINECRAFT_SERVER + ";" + COLLECTION);
    static final Member IN_LEVEL = Member.staticMethod(LOOKUP, "level", "(" + LEVEL + COLLECTION);
    static final Member TRACKING_ENTITY = Member.staticMethod(LOOKUP, "tracking",
            "(Lnet/minecraft/world/entity/Entity;" + COLLECTION);
    static final Member TRACKING_BLOCK_ENTITY = Member.staticMethod(LOOKUP, "tracking",
            "(Lnet/minecraft/world/level/block/entity/BlockEntity;" + COLLECTION);
    static final Member TRACKING_CHUNK = Member.staticMethod(LOOKUP, "tracking",
            "(" + LEVEL + "Lnet/minecraft/world/level/ChunkPos;" + COLLECTION);
    static final Member TRACKING_BLOCK = Member.staticMethod(LOOKUP, "tracking",
            "(" + LEVEL + "Lnet/minecraft/core/BlockPos;" + COLLECTION);
    static final Member AROUND_POINT = Member.staticMethod(LOOKUP, "around",
            "(" + LEVEL + "Lnet/minecraft/world/phys/Vec3;D" + COLLECTION);
    static final Member AROUND_BLOCK = Member.staticMethod(LOOKUP, "around",
            "(" + LEVEL + "Lnet/minecraft/core/Vec3i;D" + COLLECTION);

    private LegacyPlayerStreams() {}

    /** Old {@code all(MinecraftServer)}. */
    public static Stream<?> all(Object server) {
        return stream(HostNet.call(ALL, server));
    }

    /** Old {@code world(Level)}; only a server level has players to list, as before. */
    public static Stream<?> world(Object level) {
        return stream(HostNet.call(IN_LEVEL, serverLevel(level)));
    }

    /** Old {@code watching(Entity)}; a client entity has no watchers, so the stream is empty, as before. */
    public static Stream<?> watchingEntity(Object entity) {
        try {
            return stream(HostNet.call(TRACKING_ENTITY, entity));
        } catch (IllegalArgumentException clientEntity) {
            return Stream.empty();
        }
    }

    /** Old {@code watching(BlockEntity)}. */
    public static Stream<?> watchingBlockEntity(Object blockEntity) {
        return stream(HostNet.call(TRACKING_BLOCK_ENTITY, blockEntity));
    }

    /** Old {@code watching(Level, ChunkPos)}. */
    public static Stream<?> watchingChunk(Object level, Object chunkPos) {
        return stream(HostNet.call(TRACKING_CHUNK, serverLevel(level), chunkPos));
    }

    /** Old {@code watching(Level, BlockPos)}. */
    public static Stream<?> watchingBlock(Object level, Object pos) {
        return stream(HostNet.call(TRACKING_BLOCK, serverLevel(level), pos));
    }

    /** Old {@code around(Level, Vec3, double)}. */
    public static Stream<?> aroundPoint(Object level, Object point, double radius) {
        return stream(HostNet.call(AROUND_POINT, serverLevel(level), point, radius));
    }

    /** Old {@code around(Level, BlockPos, double)}; the host measures from the block's center. */
    public static Stream<?> aroundBlock(Object level, Object pos, double radius) {
        return stream(HostNet.call(AROUND_BLOCK, serverLevel(level), pos, radius));
    }

    /** Old v0 accepted only a server level here and threw for any other, so this does too. */
    private static Object serverLevel(Object level) {
        if (!HostNet.isInstance(HostNet.SERVER_LEVEL, level)) {
            throw new IllegalArgumentException("An old mod asked for the players of " + level + ", "
                    + "which is not a server level. PlayerStream only supports server levels.");
        }
        return level;
    }

    private static Stream<?> stream(Object players) {
        return ((Collection<?>) players).stream();
    }
}
