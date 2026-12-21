/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.forge.client.registries;

import com.retromod.shim.common.embedded.LegacyLog;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraftforge.registries.RegisterEvent;

/** The entries an old registration event collected, kept until Forge 26.4 fills the client registry each belongs to. */
final class LegacyClientEntries264 {

    private record Entry(Identifier id, Object value) {}

    private final String eventName;
    // Forge fills one registry at a time, so each entry waits for its own registry's event.
    private final Map<ResourceKey<?>, List<Entry>> pending = new HashMap<>();

    LegacyClientEntries264(String eventName) {
        this.eventName = eventName;
    }

    /** Queues {@code value} under the id {@code type} has in {@code types}, as 26.4 keys these registries. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    void addByType(ResourceKey<?> registry, Registry types, Object type, Object value) {
        Optional<ResourceKey<?>> key = types.getResourceKey(type);
        if (key.isEmpty()) {
            LegacyLog.warn("Retromod left out an old " + eventName + " entry for a type that is not registered: " + type);
            return;
        }
        synchronized (pending) {
            pending.computeIfAbsent(registry, wanted -> new ArrayList<>()).add(new Entry(key.get().identifier(), value));
        }
    }

    /** Adds the entries waiting for the registry {@code event} fills. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    void registerInto(RegisterEvent event) {
        ResourceKey<?> registry = event.getRegistryKey();
        List<Entry> entries;
        synchronized (pending) {
            entries = pending.remove(registry);
        }
        if (entries == null) return;
        for (Entry entry : entries) {
            try {
                event.register((ResourceKey) registry, entry.id(), entry::value);
            } catch (RuntimeException refused) {
                // A second entry under one id, such as a replaced vanilla one, is refused by the registry.
                LegacyLog.warn("Retromod could not add " + entry.id() + " from an old " + eventName + " to "
                        + registry.identifier() + ", so it keeps its first entry: " + refused);
            }
        }
    }
}
