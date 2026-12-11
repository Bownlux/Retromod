/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.registry;

import net.fabricmc.fabric.api.event.Event;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;

/** Fabric API's old {@code RegistryEntryRemovedCallback}, removed in 1.20.5 because registries no longer drop entries. */
@FunctionalInterface
public interface LegacyRegistryEntryRemovedCallback<T> {

    void onEntryRemoved(int rawId, Identifier id, T object);

    /** Old {@code RegistryEntryRemovedCallback.event(registry)}: an event that never fires, as no entry is ever removed. */
    static <T> Event<LegacyRegistryEntryRemovedCallback<T>> event(Registry<T> registry) {
        return LegacyRegistryCalls.removedEvent(registry);
    }
}
