/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.minecraft.fluid.FlowableFluid;
import net.minecraft.fluid.FluidState;
import net.minecraft.fluid.Fluids;
import net.minecraft.fluid.LavaFluid;
import net.minecraft.fluid.WaterFluid;

/** Water's and lava's old source classes and the old FALLING flag on a fluid state, which 26.4 folded into the fluid. */
public final class Test183OldWaterAndLavaForms implements Test {

    @Override
    public String description() {
        return "water and lava are still their old source classes, and clearing FALLING on a source state keeps the source";
    }

    @Override
    public TestResult run() {
        if (!(Fluids.WATER instanceof WaterFluid.Still)) {
            return TestResult.fail("water is " + Fluids.WATER.getClass().getName() + ", not WaterFluid.Still");
        }
        // Mods cast lava to its old source class to reach its methods, as Subtle Effects does for lava cauldrons.
        LavaFluid.Still lava = (LavaFluid.Still) Fluids.LAVA;
        if (!lava.getDefaultState().isStill()) return TestResult.fail("lava's default state is not a source");
        FluidState notFalling = Fluids.WATER.getDefaultState().with(FlowableFluid.FALLING, false);
        return notFalling.isStill() && notFalling.getFluid() == Fluids.WATER ? TestResult.success()
                : TestResult.fail("water's source with FALLING cleared is " + notFalling);
    }
}
