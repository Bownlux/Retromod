/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.render264;

/** Stands in for 26.4's FabricOrderedSubmitNodeCollector, whose submitItem takes an immutable mesh. */
public interface FakeCollector {
    void submitItem(FakePoseStack poseStack, FakeDisplayContext displayContext, int light, int overlay, int outlineColor, int[] tintLayers,
            FakeItemQuads quads, FakeMesh mesh, FakeFoilType foilType);
}
