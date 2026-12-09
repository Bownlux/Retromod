/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.level.levelgen.structure;

import net.minecraft.core.HolderGetter;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.Structure;

/** The registry access a structure's generation context gave old mods, which 26.4 widened to a getter provider. */
public final class LegacyGenerationContext {

    private LegacyGenerationContext() {}

    /** {@code context.registryAccess()} as a RegistryAccess; it links only on 26.4 and newer. */
    public static RegistryAccess registryAccess(Structure.GenerationContext context) {
        // World generation and the structure check still pass the level's registry access.
        HolderGetter.Provider registries = context.registryAccess();
        if (registries == null || registries instanceof RegistryAccess) return (RegistryAccess) registries;
        // The place command passes a lookup instead, and places into a level that has the registry access 26.3 passed.
        if (context.heightAccessor() instanceof Level level) return level.registryAccess();
        throw new IllegalStateException("A structure built for Minecraft 26.3 or older asked for the registry access, but "
                + "this structure generation passed only " + registries.getClass().getName() + " and no level. "
                + "Report it to Retromod with the structure mod's name.");
    }
}
