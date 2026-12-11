/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.fabricmc.fabric.api.object.builder.v1.world.poi.PointOfInterestHelper;
import net.minecraft.block.Blocks;
import net.minecraft.util.Identifier;
import net.minecraft.world.poi.PointOfInterestType;

/** An old point of interest registration, which 26.4 serves without Fabric API's PoiHelper. */
public final class Test143OldPointOfInterest implements Test {

    @Override
    public String description() {
        return "old point of interest registration for a block no vanilla point of interest uses";
    }

    @Override
    public TestResult run() {
        // Smooth basalt has no vanilla point of interest, so its states are free to map to the new type.
        PointOfInterestType type = PointOfInterestHelper.register(new Identifier("retromod_test_mod", "test143_poi"), 1, 1,
                Blocks.SMOOTH_BASALT);
        if (type == null) return TestResult.fail("the point of interest helper returned no type");
        if (!type.contains(Blocks.SMOOTH_BASALT.getDefaultState())) {
            return TestResult.fail("the new point of interest type does not match smooth basalt");
        }
        return TestResult.success();
    }
}
