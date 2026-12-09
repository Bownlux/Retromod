/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.level.block.state;

import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;

/** The block property setter 26.4 removed; it links only on 26.4 and newer. */
public final class LegacyBlockProperties264 {

    private LegacyBlockProperties264() {}

    /** {@code properties.mapColor(dye)}: the dye's map color, which 26.4 keeps in a table keyed by dye. */
    public static BlockBehaviour.Properties mapColor(BlockBehaviour.Properties properties, DyeColor color) {
        return properties.mapColor(MapColor.DYE_TO_DEFAULT_COLOR.pick(color));
    }
}
