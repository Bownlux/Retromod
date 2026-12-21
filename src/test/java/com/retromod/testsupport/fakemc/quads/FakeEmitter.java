/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.quads;

/** Stands in for 26.x's {@code QuadEmitter}. */
public interface FakeEmitter extends FakeMutable {
    @Override
    FakeEmitter uv(int vertex, float u, float v);
}
