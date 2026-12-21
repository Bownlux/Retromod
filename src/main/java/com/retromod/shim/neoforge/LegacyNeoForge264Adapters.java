/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import java.util.function.Predicate;

/** Runs the NeoForge 26.4 repairs to mod classes that extend or implement a changed NeoForge type, each where its shim turned it on. */
public final class LegacyNeoForge264Adapters {

    private LegacyNeoForge264Adapters() {}

    /** Applies each adapter whose flag {@code enabled} reports as on. */
    public static byte[] apply(byte[] classBytes, Predicate<String> enabled) {
        if (enabled.test(LegacyFlowingFluidAdapter.FLAG)) classBytes = LegacyFlowingFluidAdapter.apply(classBytes);
        if (enabled.test(LegacyDroppedTrackerAdapter.FLAG)) classBytes = LegacyDroppedTrackerAdapter.apply(classBytes);
        if (enabled.test(LegacyFluidHookAdapter.FLAG)) classBytes = LegacyFluidHookAdapter.apply(classBytes);
        if (enabled.test(LegacyScrollPanelAdapter.FLAG)) classBytes = LegacyScrollPanelAdapter.apply(classBytes);
        if (enabled.test(LegacyLayerMixinHandlers264.FLAG)) classBytes = LegacyLayerMixinHandlers264.apply(classBytes);
        if (enabled.test(LegacyCreativePagesAdapter.FLAG)) classBytes = LegacyCreativePagesAdapter.apply(classBytes);
        classBytes = LegacyNeoForgeBeta34Overrides.apply(classBytes, enabled);
        return classBytes;
    }
}
