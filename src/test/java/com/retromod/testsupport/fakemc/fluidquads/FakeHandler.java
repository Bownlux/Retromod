/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.fluidquads;

import com.retromod.testsupport.fakemc.frapi.FakeBlockAndTintGetter;
import com.retromod.testsupport.fakemc.frapi.FakeBlockState;
import com.retromod.testsupport.fakemc.frapi.FakeFluidState;

/** Stands in for 26.x's FluidRenderHandler: Fabric API's default draw, and none of the old members. */
public interface FakeHandler {

    // Fabric API's default draw: the host's own geometry, with the hook in tesselate off while it runs. It names the 26.4
    // renderer; the test loads either renderer shape under the host's name, so it fits both.
    default void renderFluid(FakeRenderer264 renderer, FakePos pos, FakeBlockAndTintGetter level, FakeRenderer264.Output output,
            FakeBlockState block, FakeFluidState fluid) {
        FakeFluidHook.enterVanillaDefault();
        try {
            renderer.tesselate(level, pos, output, block, fluid);
        } finally {
            FakeFluidHook.exitVanillaDefault();
        }
    }
}
