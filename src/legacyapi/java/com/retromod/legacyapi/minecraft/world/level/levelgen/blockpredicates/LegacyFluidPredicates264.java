/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.level.levelgen.blockpredicates;

import com.retromod.legacyapi.minecraft.world.level.material.LegacyFluids264;
import net.minecraft.core.Directional;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.levelgen.blockpredicates.BlockPredicate;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;

import java.util.ArrayList;
import java.util.List;

/** Old fluid predicates on 26.4, whose matchesFluids took every state of a fluid; 26.3 matched only the forms named. It links only on 26.4. */
public final class LegacyFluidPredicates264 {

    private LegacyFluidPredicates264() {}

    /** {@code BlockPredicate.matchesFluids(fluids)} as 26.3 matched it. */
    public static BlockPredicate matchesFluids(Fluid... fluids) {
        return matching(Vec3i.ZERO, fluids);
    }

    /** {@code BlockPredicate.matchesFluids(direction, fluids)} as 26.3 matched it, one step in that direction. */
    public static BlockPredicate matchesFluids(Directional direction, Fluid... fluids) {
        return matching(direction.getStep(), fluids);
    }

    // 26.3 kept a fluid's source and flowing forms as two fluids, so naming the source matched only its source states.
    private static BlockPredicate matching(Vec3i offset, Fluid[] fluids) {
        List<Fluid> sourceStates = new ArrayList<>();
        List<Fluid> everyState = new ArrayList<>();
        for (Fluid fluid : fluids) {
            if (!(fluid instanceof FlowingFluid flowing)) {
                // A fluid with one state, such as the empty fluid, has no source property to test.
                everyState.add(fluid);
                continue;
            }
            Fluid source = LegacyFluids264.getSource(flowing);
            // An old mod's flowing form stands for its source's flowing states, which 26.4 keeps in the source fluid.
            if (source != fluid) everyState.add(source);
            else sourceStates.add(fluid);
        }
        sourceStates.removeAll(everyState);
        if (everyState.isEmpty()) return BlockPredicate.matchesFluids(offset, sourceStates, BlockPredicate.FLUID_SOURCE_BLOCK);
        if (sourceStates.isEmpty()) return BlockPredicate.matchesFluids(offset, everyState, BlockPredicate.ANY_FLUID_STATE);
        return BlockPredicate.anyOf(BlockPredicate.matchesFluids(offset, everyState, BlockPredicate.ANY_FLUID_STATE),
                BlockPredicate.matchesFluids(offset, sourceStates, BlockPredicate.FLUID_SOURCE_BLOCK));
    }
}
