/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.registry;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.fabricmc.fabric.api.event.registry.DynamicRegistryView;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;

/** Old registry sync calls for entries a registry removes, which 1.20.5 and newer never do. */
public final class LegacyRegistryCalls {

    // One event per registry, so a mod that asks twice gets the same event back.
    private static final Map<Object, Event<?>> REMOVED = Collections.synchronizedMap(new WeakHashMap<>());

    private LegacyRegistryCalls() {}

    @SuppressWarnings("unchecked")
    static <T> Event<LegacyRegistryEntryRemovedCallback<T>> removedEvent(Registry<T> registry) {
        return (Event<LegacyRegistryEntryRemovedCallback<T>>) REMOVED.computeIfAbsent(registry,
                key -> EventFactory.<LegacyRegistryEntryRemovedCallback<T>>createArrayBacked(
                        LegacyRegistryEntryRemovedCallback.class, callbacks -> (rawId, id, object) -> {
                            for (LegacyRegistryEntryRemovedCallback<T> callback : callbacks) {
                                callback.onEntryRemoved(rawId, id, object);
                            }
                        }));
    }

    /** Old {@code DynamicRegistryView.registerEntryRemoved(key, callback)}: nothing to register, as nothing is removed. */
    public static void registerEntryRemoved(DynamicRegistryView view, ResourceKey<?> registry, Object callback) {}
}
