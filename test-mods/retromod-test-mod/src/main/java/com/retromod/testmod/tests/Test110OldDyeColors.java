/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.minecraft.block.MapColor;
import net.minecraft.util.DyeColor;

/** The old DyeColor color getters, which 26.4 removed in favor of color tables keyed by dye. */
public final class Test110OldDyeColors implements Test {

    @Override
    public String description() {
        return "old dye colors answer their firework and map colors";
    }

    @Override
    public TestResult run() {
        // Red's firework color has been 0xB3312C since fireworks gained dye colors.
        if (DyeColor.RED.getFireworkColor() != 0xB3312C) {
            return TestResult.fail("red's firework color is " + Integer.toHexString(DyeColor.RED.getFireworkColor()));
        }
        if (DyeColor.byFireworkColor(0xB3312C) != DyeColor.RED) {
            return TestResult.fail("0xB3312C is the firework color of " + DyeColor.byFireworkColor(0xB3312C));
        }
        return DyeColor.RED.getMapColor() == MapColor.RED
                ? TestResult.success()
                : TestResult.fail("red's map color is " + DyeColor.RED.getMapColor().id);
    }
}
