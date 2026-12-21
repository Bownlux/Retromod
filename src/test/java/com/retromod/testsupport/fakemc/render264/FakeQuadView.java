/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.render264;

/** Stands in for 26.4's QuadView, which kept only the form of buffer with a pose. */
public interface FakeQuadView {
    void buffer(int overlay, FakePoseStack.Pose pose, FakeVertexOut consumer);
}
