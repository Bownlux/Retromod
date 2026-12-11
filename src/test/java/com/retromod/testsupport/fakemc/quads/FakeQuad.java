/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.quads;

/** One quad that records what the rebuilt calls set, facing up unless a vertex has its own normal. */
public class FakeQuad implements FakeEmitter {
    public final float[][] pos = new float[4][3];
    public final float[][] uv = new float[4][2];
    public final int[] color = new int[4];
    public final int[] light = new int[4];
    public final float[][] normal = new float[4][];

    @Override
    public FakeVec3 faceNormal() {
        return new FakeUp();
    }

    public float x(int vertex) { return pos[vertex][0]; }
    public float y(int vertex) { return pos[vertex][1]; }
    public float z(int vertex) { return pos[vertex][2]; }
    public float u(int vertex) { return uv[vertex][0]; }
    public float v(int vertex) { return uv[vertex][1]; }
    public int color(int vertex) { return color[vertex]; }
    public int lightmap(int vertex) { return light[vertex]; }
    public boolean hasNormal(int vertex) { return normal[vertex] != null; }
    public float normalX(int vertex) { return normal[vertex][0]; }
    public float normalY(int vertex) { return normal[vertex][1]; }
    public float normalZ(int vertex) { return normal[vertex][2]; }

    public FakeMutable pos(int vertex, float x, float y, float z) {
        pos[vertex] = new float[] {x, y, z};
        return this;
    }

    public FakeMutable color(int vertex, int argb) {
        color[vertex] = argb;
        return this;
    }

    public FakeMutable color(int c0, int c1, int c2, int c3) {
        color[0] = c0;
        color[1] = c1;
        color[2] = c2;
        color[3] = c3;
        return this;
    }

    public FakeEmitter uv(int vertex, float u, float v) {
        uv[vertex] = new float[] {u, v};
        return this;
    }

    public FakeMutable lightmap(int vertex, int lightmap) {
        light[vertex] = lightmap;
        return this;
    }

    public FakeMutable uvUnitSquare() {
        return uv(0, 0, 0).uv(1, 0, 1).uv(2, 1, 1).uv(3, 1, 0);
    }
}
