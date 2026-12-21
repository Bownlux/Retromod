/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package net.fabricmc.fabric.api.client.command.v1;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;

/** Fabric API 1.17's client command manager. A compile-time stand-in, never packaged. */
public final class ClientCommandManager {
    public static final CommandDispatcher<FabricClientCommandSource> DISPATCHER = null;

    private ClientCommandManager() {}

    public static LiteralArgumentBuilder<FabricClientCommandSource> literal(String name) {
        throw new UnsupportedOperationException();
    }
}
