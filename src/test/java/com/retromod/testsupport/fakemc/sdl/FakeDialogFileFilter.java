/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.sdl;

import java.nio.ByteBuffer;

/** Stands in for {@code SDL_DialogFileFilter}: keeps the name and pattern as the strings SDL would read. */
public final class FakeDialogFileFilter {
    public String name;
    public String pattern;
    private long address;

    public static FakeDialogFileFilter calloc() {
        return new FakeDialogFileFilter();
    }

    public FakeDialogFileFilter name(ByteBuffer value) {
        name = SdlFakeState.text(value);
        return this;
    }

    public FakeDialogFileFilter pattern(ByteBuffer value) {
        pattern = SdlFakeState.text(value);
        return this;
    }

    public long address() {
        if (address == 0) address = SdlFakeState.allocate(this);
        return address;
    }

    public void free() {
        SdlFakeState.freed.incrementAndGet();
    }
}
