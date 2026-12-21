/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.saveddata;

import java.util.List;

/** Minecraft's MinecraftServer, which lists its levels. */
public final class FakeMinecraftServer {
    private final List<FakeServerLevel> levels;

    public FakeMinecraftServer(List<FakeServerLevel> levels) {
        this.levels = levels;
    }

    public Iterable<FakeServerLevel> getAllLevels() {
        return levels;
    }
}
