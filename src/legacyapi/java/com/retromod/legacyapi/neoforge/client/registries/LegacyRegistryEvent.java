/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.client.registries;

import com.retromod.shim.common.embedded.LegacyLog;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.neoforged.bus.api.Event;
import net.neoforged.fml.event.IModBusEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

/** An old registration event whose entries wait, by client registry, until NeoForge 26.4 fills that registry. */
public abstract class LegacyRegistryEvent extends Event implements IModBusEvent {

    private record Entry(Identifier id, Object value) {}

    // NeoForge fills one registry at a time, so each entry waits for its own registry's event.
    private final Map<ResourceKey<?>, List<Entry>> pending = new HashMap<>();

    LegacyRegistryEvent() {}

    /** Queues {@code value} under {@code id} for {@code registry}. */
    final void add(ResourceKey<?> registry, Identifier id, Object value) {
        synchronized (pending) {
            pending.computeIfAbsent(registry, key -> new ArrayList<>()).add(new Entry(id, value));
        }
    }

    /** Whether an entry under {@code id} waits for {@code registry}. */
    final boolean queued(ResourceKey<?> registry, Identifier id) {
        synchronized (pending) {
            return pending.getOrDefault(registry, List.of()).stream().anyMatch(entry -> entry.id().equals(id));
        }
    }

    /** Queues {@code value} under the id {@code type} has in {@code types}, as vanilla keys these registries. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    final void addByType(ResourceKey<?> registry, Registry types, Object type, Object value) {
        Optional<ResourceKey<?>> key = types.getResourceKey(type);
        if (key.isEmpty()) {
            LegacyLog.warn("Retromod left out an old " + getClass().getSimpleName() + " entry for a type that is not"
                    + " registered: " + type);
            return;
        }
        add(registry, key.get().identifier(), value);
    }

    /** Adds the entries waiting for the registry {@code event} fills. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    final void registerInto(RegisterEvent event) {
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
                LegacyLog.warn("Retromod could not add " + entry.id() + " from an old " + getClass().getSimpleName()
                        + " to " + registry.identifier() + ", so it keeps its first entry: " + refused);
            }
        }
    }
}
