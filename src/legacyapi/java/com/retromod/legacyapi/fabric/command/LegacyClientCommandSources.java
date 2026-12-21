/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.command;

import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.RegistryAccess;

/** The {@code FabricClientCommandSource.registryAccess()} 26.4 removed, when the source stopped being a {@code SharedSuggestionProvider}. */
public final class LegacyClientCommandSources {

    private LegacyClientCommandSources() {}

    /** The registries of the world the client is in, which is what the old source answered. */
    public static RegistryAccess registryAccess(FabricClientCommandSource source) {
        ClientLevel level = source.getLevel();
        if (level == null) {
            throw new IllegalStateException("A client command asked for the registries outside a world");
        }
        return level.registryAccess();
    }
}
