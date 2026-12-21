/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.gui.components.debug;

import com.retromod.shim.common.embedded.LegacyLog;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.AbstractMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.client.gui.components.debug.DebugScreenEntry;
import net.minecraft.client.gui.components.debug.DebugScreenEntryList;
import net.minecraft.client.gui.components.debug.DebugScreenEntryStatus;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;

/** 26.3's debug screen entry calls on 26.4, where the entries are a registry and each is named by its key. */
public final class LegacyDebugEntries {

    private LegacyDebugEntries() {}

    /** {@code DebugScreenEntries.ENTITY_HITBOXES} as 26.3's id, the same {@code minecraft:entity_hitboxes} 26.4's key names. */
    public static Identifier entityHitboxes() {
        return Identifier.withDefaultNamespace("entity_hitboxes");
    }

    /** A 26.3 entry constant, read from the key 26.4 declares in its place. */
    public static Identifier id(ResourceKey<?> key) {
        return key.identifier();
    }

    /** {@code list.isCurrentlyEnabled(id)}: whether the entry with that id shows. */
    public static boolean isCurrentlyEnabled(DebugScreenEntryList list, Identifier id) {
        return list.isCurrentlyEnabled(key(id));
    }

    /** {@code list.toggleStatus(id)}: toggles the entry with that id, returning whether it shows now. */
    public static boolean toggleStatus(DebugScreenEntryList list, Identifier id) {
        return list.toggleStatus(key(id));
    }

    /** {@code list.setStatus(id, status)}: sets when the entry with that id shows. */
    public static void setStatus(DebugScreenEntryList list, Identifier id, DebugScreenEntryStatus status) {
        list.setStatus(key(id), status);
    }

    /** {@code list.getStatus(id)}: when the entry with that id shows. */
    public static DebugScreenEntryStatus getStatus(DebugScreenEntryList list, Identifier id) {
        return list.getStatus(key(id));
    }

    /** {@code DebugScreenEntries.allEntries()}: every entry by id, read from 26.4's registry when called. */
    public static Map<Identifier, DebugScreenEntry> allEntries() {
        Map<Identifier, DebugScreenEntry> entries = new LinkedHashMap<>();
        Registry<DebugScreenEntry> registry = BuiltInClientRegistries.DEBUG_SCREEN_ENTRY;
        for (Identifier id : registry.keySet()) entries.put(id, registry.getValue(id));
        return entries;
    }

    /** {@code DebugScreenEntries.ENTRIES_BY_ID}: 26.3's map as a view of the registry, where a put registers the entry. */
    public static Map<Identifier, DebugScreenEntry> entriesById() {
        return EntriesById.VIEW;
    }

    // A mod that kept the old map adds to it, checks it and removes from it; the registry answers all three.
    private static final class EntriesById extends AbstractMap<Identifier, DebugScreenEntry> {
        static final EntriesById VIEW = new EntriesById();

        @Override
        public Set<Map.Entry<Identifier, DebugScreenEntry>> entrySet() {
            return allEntries().entrySet();
        }

        @Override
        public boolean containsKey(Object id) {
            return id instanceof Identifier key && BuiltInClientRegistries.DEBUG_SCREEN_ENTRY.containsKey(key);
        }

        @Override
        public DebugScreenEntry get(Object id) {
            return id instanceof Identifier key ? BuiltInClientRegistries.DEBUG_SCREEN_ENTRY.getValue(key) : null;
        }

        @Override
        public DebugScreenEntry put(Identifier id, DebugScreenEntry entry) {
            DebugScreenEntry old = get(id);
            register(id, entry);
            return old;
        }

        // A registry keeps what it holds, so a removed entry stays; the F3 screen only shows it while it is switched on.
        @Override
        public DebugScreenEntry remove(Object id) {
            LegacyLog.warnOnce("debug entry remove " + id, "An old mod removed the debug screen entry " + id + ". 26.4 keeps "
                    + "debug screen entries in a registry that cannot drop one, so it stays available on the F3 screen.");
            return get(id);
        }
    }

    /** {@code DebugScreenEntries.register(path, entry)}: 26.3 put a bare path in the {@code minecraft} namespace. */
    public static Identifier register(String path, DebugScreenEntry entry) {
        return register(Identifier.withDefaultNamespace(path), entry);
    }

    /** {@code DebugScreenEntries.register(id, entry)}: adds the entry to 26.4's client registry and returns its id, as 26.3 did. */
    public static Identifier register(Identifier id, DebugScreenEntry entry) {
        Registry<DebugScreenEntry> registry = BuiltInClientRegistries.DEBUG_SCREEN_ENTRY;
        // One old registration at a time across every mod's copy: NeoForge runs client setup on several threads.
        synchronized (registry) {
            // 26.3 replaced the entry under a taken id. A registry cannot, so the first entry stays.
            if (registry.containsKey(id)) {
                LegacyLog.warnOnce("debug entry " + id, "An old mod registered the debug screen entry " + id
                        + " a second time. 26.4 keeps the first entry under an id, so the F3 screen shows that one.");
                return id;
            }
            IllegalStateException refused = add(registry, id, entry);
            // Fabric API keeps the client registries open until Minecraft's constructor returns, so client init is in time.
            // NeoForge freezes them before client setup, where old NeoForge mods register.
            if (refused != null) refused = addReopened(registry, id, entry, refused);
            if (refused != null) {
                LegacyLog.warnOnce("debug entry " + id, "Retromod could not add the debug screen entry " + id
                        + " from an old mod, so the F3 screen does not show it: " + refused.getMessage());
            }
        }
        return id;
    }

    /** Writes one entry, or returns why the registry refused it. */
    private static IllegalStateException add(Registry<DebugScreenEntry> registry, Identifier id, DebugScreenEntry entry) {
        try {
            Registry.register(registry, id, entry);
            return null;
        } catch (IllegalStateException refused) {
            // A frozen registry and a value registered twice both refuse with IllegalStateException.
            return refused;
        }
    }

    /**
     * Adds the entry to a registry that froze before the call, the way NeoForge adds its own register events' entries:
     * reopen it, write, bind its empty tags and freeze it again. Only NeoForge's registries can reopen.
     */
    private static IllegalStateException addReopened(Registry<DebugScreenEntry> registry, Identifier id,
            DebugScreenEntry entry, IllegalStateException frozen) {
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
        try {
            return add(registry, id, entry);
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
            LegacyLog.warnOnce("debug entry refreeze", "Retromod reopened the debug screen entry registry for an old mod "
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

    // Keys are interned, so the key built here is the one the list holds.
    private static ResourceKey<DebugScreenEntry> key(Identifier id) {
        return ResourceKey.create(ClientRegistries.DEBUG_SCREEN_ENTRY, id);
    }
}
