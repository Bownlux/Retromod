/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.fluidquads;

/** Stands in for UVPair, which packs a vertex's texture coordinates into one long. */
public final class FakeUv {
    private FakeUv() {}

    public static long pack(float u, float v) {
        return (long) Float.floatToIntBits(v) << 32 | Float.floatToIntBits(u) & 0xFFFFFFFFL;
    }

    public static float unpackU(long packed) {
        return Float.intBitsToFloat((int) packed);
    }

    public static float unpackV(long packed) {
        return Float.intBitsToFloat((int) (packed >>> 32));
    }
}
