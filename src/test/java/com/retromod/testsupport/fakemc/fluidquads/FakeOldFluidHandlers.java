/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.fluidquads;

import com.retromod.testsupport.fakemc.frapi.FakeBlockAndTintGetter;
import com.retromod.testsupport.fakemc.frapi.FakeBlockState;
import com.retromod.testsupport.fakemc.frapi.FakeFluidState;

/** Old fluid handlers that draw themselves, as 1.16 to 1.21 mods wrote them, in classes Retromod's package cannot reach. */
public final class FakeOldFluidHandlers {

    private FakeOldFluidHandlers() {}

    /** Draws the block's top face at section coordinates, as old fluid renderers did. */
    static final class TopFace implements FakeHandler {
        public void renderFluid(FakePos pos, FakeBlockAndTintGetter level, FakeConsumer out, FakeBlockState block, FakeFluidState fluid) {
            float x = pos.getX() & 15, y = pos.getY() & 15, z = pos.getZ() & 15;
            vertex(out, x, y + 0.5f, z, 0.5f, 0.5f);
            vertex(out, x, y + 0.5f, z + 1, 0.5f, 0.6f);
            vertex(out, x + 1, y + 0.5f, z + 1, 0.6f, 0.6f);
            vertex(out, x + 1, y + 0.5f, z, 0.6f, 0.5f);
        }
    }

    /** Draws one face, then fails in the middle of the next vertex, as a call to a member 26.x removed would. */
    static final class FailsMidVertex implements FakeHandler {
        public void renderFluid(FakePos pos, FakeBlockAndTintGetter level, FakeConsumer out, FakeBlockState block, FakeFluidState fluid) {
            for (int vertex = 0; vertex < 4; vertex++) vertex(out, vertex, 1, 0, 0, 0);
            out.addVertex(0, 2, 0).setColor(255, 255, 255, 255);
            throw new NoSuchMethodError("a vertex member 26.x removed");
        }
    }

    /** Draws the fluid as the old default does, through super.renderFluid, then adds its own top face. */
    static final class CallsSuper implements FakeHandler {
        public void renderFluid(FakePos pos, FakeBlockAndTintGetter level, FakeConsumer out, FakeBlockState block, FakeFluidState fluid) {
            FakeSuperRender.superRenderFluid(this, pos, level, out, block, fluid);
            new TopFace().renderFluid(pos, level, out, block, fluid);
        }
    }

    // The parts an old fluid vertex had: position, color with its shade, texture coordinates, light and normal.
    static void vertex(FakeConsumer out, float x, float y, float z, float u, float v) {
        out.addVertex(x, y, z).setColor(200, 100, 50, 255).setUv(u, v).setUv2(240, 160).setNormal(0, 1, 0);
    }
}
