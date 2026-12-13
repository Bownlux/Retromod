/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import java.util.function.Predicate;

/** Runs the 26.4 low-level render class repairs that the 26.4 shim turned on. */
public final class LegacyRenderLowLevel264Adapters {

    private LegacyRenderLowLevel264Adapters() {}

    /** Returns {@code bytes} with each enabled repair applied, or unchanged when none is on or none applies. */
    public static byte[] apply(byte[] bytes, Predicate<String> enabled) {
        if (enabled.test(LegacyGuiRenderStates264.FLAG)) bytes = LegacyGuiRenderStates264.apply(bytes);
        if (enabled.test(LegacyGlTextures264.FLAG)) bytes = LegacyGlTextures264.applyCasts(bytes);
        return bytes;
    }
}
