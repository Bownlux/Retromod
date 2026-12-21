/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.quads;

/** Stands in for 26.x's {@code QuadView}, with the members the rebuilt quad calls read. */
public interface FakeView {
    FakeVec3 faceNormal();

    float x(int vertex);

    float y(int vertex);

    float z(int vertex);

    float u(int vertex);

    float v(int vertex);

    int color(int vertex);

    int lightmap(int vertex);

    boolean hasNormal(int vertex);

    float normalX(int vertex);

    float normalY(int vertex);

    float normalZ(int vertex);
}
