/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.core;

import net.minecraft.core.HolderGetter;
import net.minecraft.core.HolderLookup;

/** The lookup provider old code takes, from the wider provider 26.4 passes or returns. */
public final class LegacyLookupProviders {

    private LegacyLookupProviders() {}

    /** {@code registries} itself when it is a lookup provider, which is what 26.4 passes to block entity updates. */
    public static HolderLookup.Provider asLookup(HolderGetter.Provider registries, String call) {
        if (registries == null || registries instanceof HolderLookup.Provider) return (HolderLookup.Provider) registries;
        // A placeholder provider cannot list registries, so the old code gets the full ones of the running game.
        return LegacyRegistryContext.provider(call);
    }

    /** What an old {@code TagValueInput.lookup()} call gets from the 26.4 one, which returns the wider provider. */
    public static HolderLookup.Provider inputLookup(HolderGetter.Provider registries) {
        return asLookup(registries, "TagValueInput.lookup");
    }

    /** What an old {@code ValueInput.lookup()} call gets from the 26.4 one, the same as {@link #inputLookup}. */
    public static HolderLookup.Provider valueInputLookup(HolderGetter.Provider registries) {
        return asLookup(registries, "ValueInput.lookup");
    }
}
