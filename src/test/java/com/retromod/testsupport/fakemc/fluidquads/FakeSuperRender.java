/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.fluidquads;

import com.retromod.testsupport.fakemc.frapi.FakeBlockAndTintGetter;
import com.retromod.testsupport.fakemc.frapi.FakeBlockState;
import com.retromod.testsupport.fakemc.frapi.FakeFluidState;

/** Names Retromod's LegacyFluidRenders, where a translated old super.renderFluid goes; the test loads the real class instead. */
public final class FakeSuperRender {

    private FakeSuperRender() {}

    public static void superRenderFluid(FakeHandler handler, FakePos pos, FakeBlockAndTintGetter level, FakeConsumer out, FakeBlockState block,
            FakeFluidState fluid) {
        throw new AssertionError("the test maps this name to Retromod's LegacyFluidRenders");
    }
}
