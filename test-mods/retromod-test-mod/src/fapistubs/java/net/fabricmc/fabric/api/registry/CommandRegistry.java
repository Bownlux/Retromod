/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package net.fabricmc.fabric.api.registry;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.server.command.ServerCommandSource;

import java.util.function.Consumer;

/** Fabric API 1.14's commands v0 registry. A compile-time stand-in, never packaged. */
public class CommandRegistry {
    public static final CommandRegistry INSTANCE = null;

    public void register(boolean dedicated, Consumer<CommandDispatcher<ServerCommandSource>> consumer) {
        throw new UnsupportedOperationException();
    }
}
