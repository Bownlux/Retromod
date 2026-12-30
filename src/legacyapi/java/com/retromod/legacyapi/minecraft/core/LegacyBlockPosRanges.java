/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.core;

import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import net.minecraft.core.BlockPos;

/** The 26.2 {@code BlockPos.withinManhattanStream}, which 26.3 dropped when it renamed the per-axis walk. */
public final class LegacyBlockPosRanges {

    private LegacyBlockPosRanges() {}

    /** Old {@code withinManhattanStream(origin, reachX, reachY, reachZ)}: the host's per-axis walk as a sequential stream. */
    public static Stream<BlockPos> withinManhattanStream(BlockPos origin, int reachX, int reachY, int reachZ) {
        return StreamSupport.stream(BlockPos.withinBoxByManhattanDistance(origin, reachX, reachY, reachZ).spliterator(), false);
    }
}
