/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.render264;

/** Stands in for MutableMesh. */
public interface FakeMutableMesh extends FakeMeshView {
    FakeQuadEmitter emitter();

    FakeMesh immutableCopy();
}
