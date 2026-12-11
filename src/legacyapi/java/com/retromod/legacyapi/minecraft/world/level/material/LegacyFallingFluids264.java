/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.level.material;

import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.material.FluidState;

/** 26.3's {@code FALLING} fluid property on 26.4, which asks a fluid state whether it falls instead; it links only on 26.4 and newer. */
public final class LegacyFallingFluids264 {

    // A property with the old name, for code that only names it; no 26.4 state has it.
    private static final BooleanProperty FALLING = BooleanProperty.create("falling");

    private LegacyFallingFluids264() {}

    /** A read of {@code FlowingFluid.FALLING} or {@code BlockStateProperties.FALLING}. */
    public static BooleanProperty falling() {
        return FALLING;
    }

    /** {@code state.getValue(FALLING)}: whether a fluid state falls, or the value a mod's own block keeps for the property. */
    public static Comparable<?> fallingValue(Object state) {
        if (state instanceof FluidState fluid) return Boolean.valueOf(fluid.isFalling());
        if (state instanceof BlockState block && block.hasProperty(FALLING)) return block.getValue(FALLING);
        throw new IllegalArgumentException("Cannot get property falling as it does not exist in " + state);
    }
}
