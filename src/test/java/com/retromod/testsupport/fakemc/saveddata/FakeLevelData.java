/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.saveddata;

/** A mod's saved data, which remembers the level its factory was handed. */
public final class FakeLevelData extends FakeSavedData {
    public final Object level;

    public FakeLevelData(Object level) {
        this.level = level;
    }
}
