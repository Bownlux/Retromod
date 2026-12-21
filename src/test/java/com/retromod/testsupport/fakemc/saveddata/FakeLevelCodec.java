/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.saveddata;

/** A mod's codec, which remembers the level its factory was handed. */
public final class FakeLevelCodec<A> implements FakeCodec<A> {
    public final Object level;

    public FakeLevelCodec(Object level) {
        this.level = level;
    }

    @Override
    public FakeCodec<A> resolved() {
        return this;
    }
}
