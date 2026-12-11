/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.fluidquads;

import com.retromod.testsupport.fakemc.frapi.FakeBlockAndTintGetter;
import com.retromod.testsupport.fakemc.frapi.FakeBlockState;
import com.retromod.testsupport.fakemc.frapi.FakeFluidState;

/** Stands in for 26.4's FluidRenderer, whose output takes whole quads; its draw puts one upward face of the block. */
public class FakeRenderer264 {
    /** The color, shade and light the host passes with each quad. */
    public static final int COLOR = 0xFF3F76E4, SHADE = 204, LIGHT = 0x00A000F0;

    public FakeRenderer264() {}

    public void tesselate(FakeBlockAndTintGetter level, FakePos pos, Output output, FakeBlockState block, FakeFluidState fluid) {
        // Fabric API's hook: the fluid's registered handler draws instead, unless Fabric's default draw is running.
        if (FakeFluidHook.handOff(this, level, pos, output, block, fluid)) return;
        FakeQuad quad = new FakeQuad(new FakeVec3(0, 0.875f, 0), new FakeVec3(0, 0.875f, 1), new FakeVec3(1, 0.875f, 1),
                new FakeVec3(1, 0.875f, 0), FakeUv.pack(0, 0), FakeUv.pack(0, 0.1f), FakeUv.pack(0.1f, 0.1f), FakeUv.pack(0.1f, 0),
                FakeFace.UP, null);
        output.put(FakeLayer.TRANSLUCENT, pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15, quad, COLOR, SHADE, LIGHT);
    }

    /** Stands in for 26.4's FluidRenderer.Output. */
    public interface Output {
        void put(FakeLayer layer, float x, float y, float z, FakeQuad quad, int color, int shade, int light);
    }
}
