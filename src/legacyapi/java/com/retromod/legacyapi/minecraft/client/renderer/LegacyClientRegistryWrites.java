/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer;

import com.retromod.shim.common.embedded.LegacyLog;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;

/** Adds an old mod's entry to one of 26.4's client registries, which replaced the static maps and id mappers 26.3 had. */
public final class LegacyClientRegistryWrites {

    private LegacyClientRegistryWrites() {}

    /** Adds one value, reopening a registry NeoForge froze before the old call; a refusal is logged, never thrown. */
    public static <T> void add(Registry<T> registry, Identifier id, T value, String what) {
        if (id == null) {
            LegacyLog.warn("An old mod registered a " + what + " for a type that is not registered, so Retromod left it out.");
            return;
        }
        // One old registration at a time across every mod's copy: NeoForge runs client setup on several threads.
        synchronized (registry) {
            // 26.3 replaced the value of an id that already had one. A registry cannot, so the first one stays.
            if (registry.containsKey(id)) {
                LegacyLog.warnOnce(what + " " + id, "An old mod registered a second " + what + " for " + id
                        + ". 26.4 keeps the first one registered for an id, so that one is used.");
                return;
            }
            IllegalStateException refused = write(registry, id, value);
            // Fabric API keeps the client registries open until Minecraft's constructor returns, so client init is in time.
            // NeoForge freezes them before client setup, where old NeoForge mods register.
            if (refused != null) refused = writeReopened(registry, id, value, refused);
            if (refused != null) {
                LegacyLog.warnOnce(what + " " + id, "Retromod could not add the " + what + " " + id + " from an old mod: "
                        + refused.getMessage());
            }
        }
    }

    private static <T> IllegalStateException write(Registry<T> registry, Identifier id, T value) {
        try {
            Registry.register(registry, id, value);
            return null;
        } catch (IllegalStateException refused) {
            // A frozen registry and a value registered twice both refuse with IllegalStateException.
            return refused;
        }
    }

    // Reopens a frozen registry the way NeoForge adds its own register events' entries, writes, and freezes it again.
    private static <T> IllegalStateException writeReopened(Registry<T> registry, Identifier id, T value,
            IllegalStateException frozen) {
        // Read through Object, so the call names Object.getClass, which every host has, not Registry.getClass.
        Object host = registry;
        Method unfreeze = declared(host.getClass(), "unfreeze", boolean.class);
        if (unfreeze == null) return frozen;
        try {
            unfreeze.setAccessible(true);
            // The same argument NeoForge's RegistryManager passes when it reopens the client registries.
            unfreeze.invoke(host, true);
        } catch (ReflectiveOperationException | RuntimeException closed) {
            return frozen;
        }
        try {
            return write(registry, id, value);
        } finally {
            refreeze(host);
        }
    }

    // A registry left open would accept writes the host never expects, so a failed refreeze is reported.
    private static void refreeze(Object registry) {
        try {
            registry.getClass().getMethod("bindAllTagsToEmpty").invoke(registry);
            registry.getClass().getMethod("freeze").invoke(registry);
        } catch (ReflectiveOperationException | RuntimeException failed) {
            Throwable cause = failed instanceof InvocationTargetException wrapped ? wrapped.getCause() : failed;
            LegacyLog.warnOnce("client registry refreeze", "Retromod reopened a client registry for an old mod and could "
                    + "not freeze it again: " + cause);
        }
    }

    /** The method {@code name} a class or one of its superclasses declares, at any access, or null. */
    private static Method declared(Class<?> type, String name, Class<?>... parameters) {
        for (Class<?> owner = type; owner != null; owner = owner.getSuperclass()) {
            try {
                return owner.getDeclaredMethod(name, parameters);
            } catch (NoSuchMethodException notHere) {
                // Look one class up.
            }
        }
        return null;
    }
}
