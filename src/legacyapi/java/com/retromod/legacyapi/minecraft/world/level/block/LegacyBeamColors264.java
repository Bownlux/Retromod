/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.level.block;

import com.retromod.legacyapi.minecraft.world.item.LegacyDyeColors;
import net.minecraft.world.item.DyeColor;

/** 26.3's dye-valued beacon beam color on 26.4, which returns the beam color itself; it links only on 26.4 and newer. */
public final class LegacyBeamColors264 {

    private LegacyBeamColors264() {}

    /** The dye of a 26.4 beam color: 26.4 colors a beam with the dye's texture tint, which differs for every dye. */
    public static DyeColor dyeOf(int color) {
        for (DyeColor dye : DyeColor.values()) {
            if (LegacyDyeColors.textureDiffuseColor(dye) == color) return dye;
        }
        // A mod's own beam color that is no dye's tint; 26.3 had no such color, so white stands in as the beacon's own.
        return DyeColor.WHITE;
    }

    /** The beam color 26.4 asks a block for, from the dye an old block returns. */
    public static int beamColor(DyeColor dye) {
        return LegacyDyeColors.textureDiffuseColor(dye);
    }
}
