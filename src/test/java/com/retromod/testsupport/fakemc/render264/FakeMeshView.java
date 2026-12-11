/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.render264;

/** Stands in for MeshView. */
public interface FakeMeshView {
    void outputTo(FakeQuadEmitter emitter);
}
