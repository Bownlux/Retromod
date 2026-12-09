/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.core.registries;

import net.minecraft.core.HolderGetter;
import net.minecraft.core.Registry;
import net.minecraft.core.WritableRegistry;

/** Built-in registry calls 26.4 removed, answered by the registry's own members. */
public final class LegacyBuiltInRegistries {

    private LegacyBuiltInRegistries() {}

    /** {@code BuiltInRegistries.acquireBootstrapRegistrationLookup(registry)}: the writable registry's registration lookup. */
    public static <T> HolderGetter<T> acquireBootstrapRegistrationLookup(Registry<T> registry) {
        // Like the removed call, a registry that takes no registrations fails the cast, and a frozen one throws IllegalStateException.
        return ((WritableRegistry<T>) registry).createRegistrationLookup();
    }
}
