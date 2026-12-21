/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.saveddata;

import java.util.function.Supplier;

/** Minecraft's SavedDataType from 26.4.0.34 on: an id, a constructor, a codec and a fix type. */
public final class FakeSavedDataType<T extends FakeSavedData> {
    private final Supplier<T> constructor;
    private final FakeCodec<T> codec;

    public FakeSavedDataType(FakeIdentifier id, Supplier<T> constructor, FakeCodec<T> codec, FakeDataFixTypes fixType) {
        this.constructor = constructor;
        this.codec = codec;
    }

    public Supplier<T> constructor() {
        return constructor;
    }

    public FakeCodec<T> codec() {
        return codec;
    }
}
