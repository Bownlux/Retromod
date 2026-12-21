/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.quads;

/** Stands in for 26.x's {@code MutableQuadView}. */
public interface FakeMutable extends FakeView {
    FakeMutable pos(int vertex, float x, float y, float z);

    FakeMutable color(int vertex, int color);

    FakeMutable color(int c0, int c1, int c2, int c3);

    FakeMutable uv(int vertex, float u, float v);

    FakeMutable lightmap(int vertex, int lightmap);

    FakeMutable uvUnitSquare();
}
