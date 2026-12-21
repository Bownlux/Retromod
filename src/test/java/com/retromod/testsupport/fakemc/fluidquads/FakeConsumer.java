/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.fluidquads;

/** Stands in for VertexConsumer. */
public interface FakeConsumer {
    FakeConsumer addVertex(float x, float y, float z);

    FakeConsumer setColor(int red, int green, int blue, int alpha);

    FakeConsumer setColor(int argb);

    FakeConsumer setUv(float u, float v);

    FakeConsumer setUv1(int u, int v);

    FakeConsumer setUv2(int u, int v);

    FakeConsumer setUv3(float u, float v);

    FakeConsumer setNormal(float x, float y, float z);

    FakeConsumer setLineWidth(float width);
}
