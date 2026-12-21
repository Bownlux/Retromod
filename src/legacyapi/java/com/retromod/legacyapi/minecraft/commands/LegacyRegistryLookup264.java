/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.commands;

import com.retromod.legacyapi.minecraft.core.LegacyRegistryContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;

/** A registry lookup a 26.3 command took from its build context, which reads the registries running when it is used. */
final class LegacyRegistryLookup264<T> implements HolderLookup.RegistryLookup.Delegate<T> {

    private final ResourceKey<? extends Registry<? extends T>> key;

    LegacyRegistryLookup264(ResourceKey<? extends Registry<? extends T>> key) {
        this.key = key;
    }

    @Override
    public ResourceKey<? extends Registry<? extends T>> key() {
        return key;
    }

    @Override
    public HolderLookup.RegistryLookup<T> parent() {
        return registries("CommandBuildContext.lookupOrThrow").lookupOrThrow(key);
    }

    /** The registries of the save, server or world running now, including a single-player world's server. */
    static HolderLookup.Provider registries(String call) {
        HolderLookup.Provider registries = LegacyRegistryContext.current();
        // The single-player server's own thread reads its registries, not the client world's copy, which lacks worldgen and loot.
        if (registries == null) registries = IntegratedServer.onItsThread();
        if (registries == null) registries = LegacyRegistryContext.available();
        if (registries == null) registries = IntegratedServer.find();
        if (registries != null) return registries;
        throw new IllegalStateException("A mod built for 26.3 read registries for its command (" + call
                + "), and no server or world is running to answer it.");
    }

    // The single-player server, in a class of its own: a dedicated server has no client classes.
    private static final class IntegratedServer {
        // Set once a dedicated server shows it has no client classes, so later lookups stop trying.
        private static volatile boolean noClient;

        /** The single-player server's registries, or null without one. */
        static HolderLookup.Provider find() {
            MinecraftServer server = server();
            return server == null ? null : server.registryAccess();
        }

        /** The same, but only on the single-player server's own thread. */
        static HolderLookup.Provider onItsThread() {
            MinecraftServer server = server();
            return server != null && server.isSameThread() ? server.registryAccess() : null;
        }

        private static MinecraftServer server() {
            if (noClient) return null;
            try {
                Minecraft minecraft = Minecraft.getInstance();
                return minecraft == null ? null : minecraft.getSingleplayerServer();
            } catch (LinkageError missing) {
                noClient = true;
                return null;
            } catch (RuntimeException notReady) {
                return null;
            }
        }
    }
}
