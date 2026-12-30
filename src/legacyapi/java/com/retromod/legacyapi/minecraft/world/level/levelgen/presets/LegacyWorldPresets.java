/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.level.levelgen.presets;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.levelgen.WorldDimensions;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

/** The 26.1 {@code WorldPresets} member 26.2 removed. */
public final class LegacyWorldPresets {

    private LegacyWorldPresets() {}

    /** Old {@code createFlatWorldDimensions(registries)}: the dimensions of the flat preset, which 26.2 still has. */
    public static WorldDimensions createFlatWorldDimensions(HolderLookup.Provider registries) {
        // Not 26.2's createTestWorldDimensions, which reads the new flat_all_dimensions preset instead.
        WorldPreset flat = registries.lookupOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT).value();
        return flat.createWorldDimensions();
    }
}
