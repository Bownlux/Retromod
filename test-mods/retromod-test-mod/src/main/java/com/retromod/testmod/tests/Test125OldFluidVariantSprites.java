/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.fabricmc.api.EnvType;
import net.fabricmc.fabric.api.transfer.v1.client.fluid.FluidVariantRendering;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.texture.Sprite;
import net.minecraft.fluid.Fluids;

/** A tank screen asks the 1.20.1 transfer API for water's sprites, which 26.x reads from the fluid's model. */
public final class Test125OldFluidVariantSprites implements Test {

    @Override
    public String description() {
        return "1.20.1 FluidVariantRendering.getSprites and getSprite for water";
    }

    @Override
    public TestResult run() {
        // Sprites exist only on a client, once its models have loaded.
        if (FabricLoader.getInstance().getEnvironmentType() != EnvType.CLIENT) return TestResult.success();
        FluidVariant water = FluidVariant.of(Fluids.WATER);
        Sprite[] sprites = FluidVariantRendering.getSprites(water);
        if (sprites == null || sprites.length < 2) return TestResult.fail("water has " + (sprites == null ? "no" : sprites.length) + " sprites");
        Sprite still = FluidVariantRendering.getSprite(water);
        return still == sprites[0] ? TestResult.success() : TestResult.fail("getSprite is not the first of getSprites");
    }
}
