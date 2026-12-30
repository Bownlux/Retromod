/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

/** Maps {@code BlockPos.withinManhattan} with a reach per axis to the name 26.3 gave it, and rebuilds its stream form. */
public final class LegacyBlockPosRanges263 {

    static final String BLOCK_POS = "net/minecraft/core/BlockPos";
    static final String HELPER = RebuiltApiClasses.ROOT + "minecraft/core/LegacyBlockPosRanges";
    static final String WALK = "(Lnet/minecraft/core/BlockPos;III)Ljava/lang/Iterable;";
    static final String STREAM = "(Lnet/minecraft/core/BlockPos;III)Ljava/util/stream/Stream;";
    /** 26.3's name for the per-axis walk; it builds the same iterator from the same arguments. */
    static final String HOST_WALK = "withinBoxByManhattanDistance";

    private LegacyBlockPosRanges263() {}

    /** Registers the mapping where the host renamed the walk. */
    public static void register(RetromodTransformer t) {
        if (renamedPerAxisWalk(ClassResourceInspector.read(BLOCK_POS))) registerRedirects(t);
    }

    /** Unconditional registration for transform-shape tests. */
    static void registerRedirects(RetromodTransformer t) {
        t.registerMethodRedirect(BLOCK_POS, "withinManhattan", WALK, BLOCK_POS, HOST_WALK, WALK);
        // The host has no stream form, so a one-line helper streams the host's walk, as 26.1's did.
        RebuiltApiClasses.registerTree(t, HELPER);
        t.registerMethodRedirect(BLOCK_POS, "withinManhattanStream", STREAM, HELPER, "withinManhattanStream", STREAM);
    }

    /** Whether the host's {@code BlockPos} has the per-axis walk only under 26.3's name; offline the version decides. */
    static boolean renamedPerAxisWalk(ClassNode blockPos) {
        if (blockPos == null) return RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, "26.3") >= 0;
        return !hasWalk(blockPos, "withinManhattan") && hasWalk(blockPos, HOST_WALK);
    }

    private static boolean hasWalk(ClassNode blockPos, String name) {
        for (MethodNode method : blockPos.methods) {
            if (method.name.equals(name) && method.desc.equals(WALK)) return true;
        }
        return false;
    }
}
