/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package net.fabricmc.fabric.api.event.server;

import net.fabricmc.fabric.api.event.Event;
import net.minecraft.server.MinecraftServer;

/** Fabric API 1.16's events lifecycle v0 start callback. A compile-time stand-in, never packaged. */
@FunctionalInterface
public interface ServerStartCallback {
    Event<ServerStartCallback> EVENT = null;

    void onStartServer(MinecraftServer server);
}
