/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.saveddata;

/** Minecraft's ServerLevel, with its own data storage. */
public final class FakeServerLevel {
    private final FakeSavedDataStorage storage = new FakeSavedDataStorage();

    public FakeSavedDataStorage getDataStorage() {
        return storage;
    }
}
