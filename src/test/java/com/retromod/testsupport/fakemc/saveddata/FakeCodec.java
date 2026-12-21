/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.saveddata;

import java.util.function.Supplier;

/** DataFixerUpper's Codec, as LegacySavedDataTypes builds one. */
public interface FakeCodec<A> {
    /** The codec this one stands for. */
    FakeCodec<A> resolved();

    static <A> FakeCodec<A> lazyInitialized(Supplier<FakeCodec<A>> codec) {
        return new FakeLazyCodec<>(codec);
    }
}
