/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.core;

import com.retromod.legacyapi.forge.LegacySharedSlots;
import java.lang.reflect.Method;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.HolderLookup;
import net.minecraft.server.MinecraftServer;

/** The registries of the save or load running on this thread, for old NBT code that is no longer passed them. */
public final class LegacyRegistryContext {

    // Every translated jar's copy shares one slot, so a save that runs another mod's old code passes its registries on.
    static final String SLOT = "registry-context";
    static final int PROTOCOL = 1;

    @SuppressWarnings("unchecked")
    private static final ThreadLocal<Object> CURRENT =
            LegacySharedSlots.get(SLOT, PROTOCOL, ThreadLocal.class, ThreadLocal::new);

    private LegacyRegistryContext() {}

    /** Makes {@code registries} current on this thread and returns what they replace, for {@link #exit}. */
    public static Object enter(HolderLookup.Provider registries) {
        Object previous = CURRENT.get();
        CURRENT.set(registries);
        return previous;
    }

    /** Puts back what {@link #enter} returned, so a save nested in another one leaves the outer registries current. */
    public static void exit(Object previous) {
        if (previous == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(previous);
        }
    }

    /** The registries of the save or load running on this thread, or null outside one. */
    public static HolderLookup.Provider current() {
        Object current = CURRENT.get();
        return current instanceof HolderLookup.Provider registries ? registries : null;
    }

    /** The current registries, else the running server's, else the client world's, for the old call {@code call}. */
    public static HolderLookup.Provider provider(String call) {
        HolderLookup.Provider registries = available();
        if (registries != null) return registries;
        // Built-in registries cannot encode data-driven content such as enchantments, so Retromod does not guess.
        throw new IllegalStateException("Retromod found no registries for the old call " + call
                + ": no save or load is running on this thread, no server is running, and no world is loaded");
    }

    /** The current registries, else the running server's (Forge, NeoForge, or a Fabric dedicated server), else the client world's, or null. */
    public static HolderLookup.Provider available() {
        HolderLookup.Provider current = current();
        if (current != null) return current;
        HolderLookup.Provider registries = ServerHooks.find();
        return registries != null ? registries : ClientRegistries.find();
    }

    // Each loader's way to the running server, looked up once in the loader that defined this copy: a class it cannot
    // find now, it never finds later. The names are strings, so a jar for one loader names no other loader's class.
    private static final class ServerHooks {
        static final Method FORGE_SERVER = method("net.minecraftforge.server.ServerLifecycleHooks", "getCurrentServer");
        static final Method NEOFORGE_SERVER = method("net.neoforged.neoforge.server.ServerLifecycleHooks", "getCurrentServer");
        static final Method FABRIC_LOADER = method("net.fabricmc.loader.api.FabricLoader", "getInstance");
        static final Method FABRIC_GAME = method("net.fabricmc.loader.api.FabricLoader", "getGameInstance");

        /** The running server's registries through whichever hook this loader has, or null. */
        static HolderLookup.Provider find() {
            HolderLookup.Provider registries = registriesOf(call(FORGE_SERVER, null));
            if (registries == null) registries = registriesOf(call(NEOFORGE_SERVER, null));
            // Fabric Loader's game instance is the server on a dedicated server.
            if (registries == null) {
                Object fabric = call(FABRIC_LOADER, null);
                if (fabric != null) registries = registriesOf(call(FABRIC_GAME, fabric));
            }
            return registries;
        }

        private static Method method(String owner, String name) {
            try {
                return Class.forName(owner, false, LegacyRegistryContext.class.getClassLoader()).getMethod(name);
            } catch (ReflectiveOperationException | LinkageError | RuntimeException notThisLoader) {
                return null;
            }
        }

        private static Object call(Method method, Object receiver) {
            if (method == null) return null;
            try {
                return method.invoke(receiver);
            } catch (ReflectiveOperationException | LinkageError | RuntimeException failed) {
                return null;
            }
        }

        private static HolderLookup.Provider registriesOf(Object server) {
            try {
                return server instanceof MinecraftServer running ? running.registryAccess() : null;
            } catch (LinkageError | RuntimeException failed) {
                return null;
            }
        }
    }

    // The client world, in a class of its own: a dedicated server has no client classes.
    private static final class ClientRegistries {
        static HolderLookup.Provider find() {
            try {
                Minecraft minecraft = Minecraft.getInstance();
                ClientLevel level = minecraft == null ? null : minecraft.level;
                return level == null ? null : level.registryAccess();
            } catch (LinkageError | RuntimeException noClient) {
                return null;
            }
        }
    }
}
