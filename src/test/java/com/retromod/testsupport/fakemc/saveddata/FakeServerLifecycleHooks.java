/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.saveddata;

/** NeoForge's ServerLifecycleHooks, with the running server set by the test. */
public final class FakeServerLifecycleHooks {
    private static FakeMinecraftServer server;

    public static FakeMinecraftServer getCurrentServer() {
        return server;
    }

    public static void setCurrentServer(FakeMinecraftServer running) {
        server = running;
    }
}
