/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.fluidquads;

import com.retromod.testsupport.fakemc.frapi.FakeBlockAndTintGetter;
import com.retromod.testsupport.fakemc.frapi.FakeBlockState;
import com.retromod.testsupport.fakemc.frapi.FakeFluidState;

/** Stands in for FluidRenderer up to 26.3, whose output hands out a vertex builder per layer; its draw writes one face. */
public class FakeRenderer263 {
    public FakeRenderer263() {}

    public void tesselate(FakeBlockAndTintGetter level, FakePos pos, Output output, FakeBlockState block, FakeFluidState fluid) {
        // Fabric API's hook: the fluid's registered handler draws instead, unless Fabric's default draw is running.
        if (FakeFluidHook.handOff(this, level, pos, output, block, fluid)) return;
        FakeConsumer out = output.getBuilder(FakeLayer.TRANSLUCENT);
        for (int vertex = 0; vertex < 4; vertex++) {
            out.addVertex(vertex, 1, 0).setColor(-1).setUv(0.025f * vertex, 0.05f).setUv2(240, 240).setNormal(0, 1, 0);
        }
    }

    /** Stands in for FluidRenderer.Output up to 26.3. */
    public interface Output {
        FakeConsumer getBuilder(FakeLayer layer);
    }
}
