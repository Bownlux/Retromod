/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.saveddata;

import java.util.function.Supplier;

/** A codec made when it is first used. */
public final class FakeLazyCodec<A> implements FakeCodec<A> {
    private final Supplier<FakeCodec<A>> codec;

    public FakeLazyCodec(Supplier<FakeCodec<A>> codec) {
        this.codec = codec;
    }

    @Override
    public FakeCodec<A> resolved() {
        return codec.get();
    }
}
