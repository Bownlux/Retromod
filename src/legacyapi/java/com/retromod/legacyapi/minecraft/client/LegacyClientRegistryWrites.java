/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client;

import com.retromod.shim.common.embedded.LegacyLog;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;

/** Adds an old mod's entry to one of 26.4's client registries, which replaced the maps 26.3's register calls wrote. */
public final class LegacyClientRegistryWrites {

    private LegacyClientRegistryWrites() {}

    /** Adds {@code value} under {@code id}, keeping the first value of a taken id; {@code what} names the entry in the log. */
    public static <T> void register(Registry<T> registry, Identifier id, T value, String what) {
        // One old registration at a time across every mod's copy: NeoForge runs client setup on several threads.
        synchronized (registry) {
            // A registry cannot replace a value, so the first one stays.
            if (registry.containsKey(id)) {
                LegacyLog.warnOnce(what + " " + id, "An old mod registered the " + what + " " + id
                        + " a second time. 26.4 keeps the first one under an id, so the game uses that one.");
                return;
            }
            IllegalStateException refused = add(registry, id, value);
            // Fabric API keeps the client registries open until Minecraft's constructor returns, so client init is in time.
            // NeoForge freezes them before client setup, where old NeoForge and Forge mods register.
            if (refused != null) refused = addReopened(registry, id, value, refused);
            if (refused != null) {
                LegacyLog.warnOnce(what + " " + id, "Retromod could not add the " + what + " " + id
                        + " from an old mod, so the game does not use it: " + refused.getMessage());
            }
        }
    }

    /** Writes one entry, or returns why the registry refused it. */
    private static <T> IllegalStateException add(Registry<T> registry, Identifier id, T value) {
        try {
            Registry.register(registry, id, value);
            return null;
        } catch (IllegalStateException refused) {
            // A frozen registry and a value registered twice both refuse with IllegalStateException.
            return refused;
        }
    }

    /** Adds the entry to a registry that froze first by reopening it, as only NeoForge's registries can. */
    private static <T> IllegalStateException addReopened(Registry<T> registry, Identifier id, T value,
            IllegalStateException frozen) {
        // Read through Object, so the call names Object.getClass, which every host has, not Registry.getClass.
        Object host = registry;
        Method unfreeze = declared(host.getClass(), "unfreeze", boolean.class);
        if (unfreeze == null) return frozen;
        try {
            unfreeze.setAccessible(true);
            // The same argument NeoForge's RegistryManager passes when it reopens the client registries.
            unfreeze.invoke(registry, true);
        } catch (ReflectiveOperationException | RuntimeException closed) {
            return frozen;
        }
        // Write, then bind the registry's empty tags and freeze it again, as NeoForge does after its register events.
        try {
            return add(registry, id, value);
        } finally {
            refreeze(registry);
        }
    }

    // A registry left open would accept writes the host never expects, so a failed refreeze is reported.
    private static void refreeze(Object registry) {
        try {
            registry.getClass().getMethod("bindAllTagsToEmpty").invoke(registry);
            registry.getClass().getMethod("freeze").invoke(registry);
        } catch (ReflectiveOperationException | RuntimeException failed) {
            Throwable cause = failed instanceof InvocationTargetException wrapped ? wrapped.getCause() : failed;
            LegacyLog.warnOnce("client registry refreeze " + registry, "Retromod reopened a client registry for an old mod "
                    + "and could not freeze it again: " + cause);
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
