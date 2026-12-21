/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.commands;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;

import java.util.Optional;
import java.util.stream.Stream;

/** Registry provider calls an old mod makes on what may be 26.4's build context, which is no provider any more. */
public final class LegacyBuildContextLookups264 {

    private LegacyBuildContextLookups264() {}

    /** {@code provider.lookup(key)}: a real provider answers itself, a 26.4 build context with the running registries. */
    @SuppressWarnings({"rawtypes", "unchecked"})
    public static Optional<?> lookup(Object provider, ResourceKey key) {
        if (provider instanceof HolderLookup.Provider registries) return registries.lookup(key);
        return LegacyRegistryLookup264.registries("HolderLookup.Provider.lookup").lookup(key);
    }

    /** {@code provider.listRegistryKeys()}, answered the same way. */
    public static Stream<ResourceKey<? extends Registry<?>>> listRegistryKeys(Object provider) {
        if (provider instanceof HolderLookup.Provider registries) return registries.listRegistryKeys();
        return LegacyRegistryLookup264.registries("HolderLookup.Provider.listRegistryKeys").listRegistryKeys();
    }

    /** {@code provider.lookupOrThrow(key)}: a 26.4 build context gets a lookup that reads the running registries when used. */
    @SuppressWarnings({"rawtypes", "unchecked"})
    public static HolderLookup.RegistryLookup<?> lookupOrThrow(Object provider, ResourceKey key) {
        if (provider instanceof HolderLookup.Provider registries) return registries.lookupOrThrow(key);
        return new LegacyRegistryLookup264(key);
    }
}
