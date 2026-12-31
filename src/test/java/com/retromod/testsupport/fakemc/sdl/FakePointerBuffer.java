/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.sdl;

/** Stands in for LWJGL's {@code PointerBuffer}: the addresses of a mod's glob strings. */
public final class FakePointerBuffer {
    private final long[] addresses;

    public FakePointerBuffer(long[] addresses) {
        this.addresses = addresses;
    }

    public int position() {
        return 0;
    }

    public int limit() {
        return addresses.length;
    }

    public long get(int index) {
        return addresses[index];
    }
}
