/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.forge.common;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;
import net.minecraft.server.players.UserNameToIdResolver;
import net.minecraftforge.server.ServerLifecycleHooks;

/** Forge 26.3's {@code UsernameCache} on Forge 26.4, answered by the running server's name and id cache, which keeps the same names. */
public final class LegacyUsernameCache264 {

    private LegacyUsernameCache264() {}

    /** {@code getLastKnownUsername(id)}: the name the server's cache holds for the player, or null. */
    public static String getLastKnownUsername(UUID id) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || id == null) return null;
        UserNameToIdResolver cache = server.services().nameToIdCache();
        return cache == null ? null : cache.get(id).map(NameAndId::name).orElse(null);
    }

    /** {@code containsUUID(id)}: whether the server's cache knows the player. */
    public static boolean containsUUID(UUID id) {
        return getLastKnownUsername(id) != null;
    }

    /** {@code getMap()}: the players online now, since the server's cache cannot list every name it holds. */
    public static Map<UUID, String> getMap() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return Collections.emptyMap();
        Map<UUID, String> names = new LinkedHashMap<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            NameAndId entry = player.nameAndId();
            names.put(entry.id(), entry.name());
        }
        return Collections.unmodifiableMap(names);
    }
}
