/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.render264;

/** Stands in for the renderer API's Renderer, whose get answers the test game's renderer. */
public interface FakeRenderer {
    static FakeRenderer get() {
        return FakeMeshes.RENDERER;
    }

    FakeMutableMesh mutableMesh();
}
