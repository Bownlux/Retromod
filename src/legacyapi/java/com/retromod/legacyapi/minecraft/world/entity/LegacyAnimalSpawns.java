/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.entity;

import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndLightGetter;

/** A mod animal's spawn rule calls into {@code Animal} with the client tint getter, which 26.1 no longer takes there. */
public final class LegacyAnimalSpawns {

    private LegacyAnimalSpawns() {}

    /** Old {@code Animal.isBrightEnoughToSpawn(level, pos)}: an animal spawns where the raw light is above 8. */
    public static boolean isBrightEnoughToSpawn(BlockAndTintGetter level, BlockPos pos) {
        // Spawn rules run with a server level or a world-gen region, which is no client tint getter, so the
        // light is read through the common getter they do implement. The descriptor keeps the old type,
        // because a static call that names the mod's own animal class only takes a same-descriptor redirect.
        return ((BlockAndLightGetter) (Object) level).getRawBrightness(pos, 0) > 8;
    }
}
