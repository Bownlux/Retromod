/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package net.fabricmc.fabric.api.event.server;

import net.fabricmc.fabric.api.event.Event;
import net.minecraft.server.MinecraftServer;

/** Fabric API 1.16's events lifecycle v0 tick callback. A compile-time stand-in, never packaged. */
@FunctionalInterface
public interface ServerTickCallback {
    Event<ServerTickCallback> EVENT = null;

    void tick(MinecraftServer server);
}
