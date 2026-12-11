/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.fluidquads;

/** Stands in for BakedQuad in its 26.1 to 26.4 shape: four positions, four packed texture coordinates and a face. */
public final class FakeQuad {
    private final FakeVec3c[] positions;
    private final long[] uvs;
    private final FakeFace direction;
    private final MaterialInfo materialInfo;

    public FakeQuad(FakeVec3c position0, FakeVec3c position1, FakeVec3c position2, FakeVec3c position3, long uv0, long uv1, long uv2,
            long uv3, FakeFace direction, MaterialInfo materialInfo) {
        this.positions = new FakeVec3c[]{position0, position1, position2, position3};
        this.uvs = new long[]{uv0, uv1, uv2, uv3};
        this.direction = direction;
        this.materialInfo = materialInfo;
    }

    public FakeVec3c position(int vertex) {
        return positions[vertex];
    }

    public long packedUV(int vertex) {
        return uvs[vertex];
    }

    public FakeFace direction() {
        return direction;
    }

    public MaterialInfo materialInfo() {
        return materialInfo;
    }

    /** Stands in for BakedQuad.MaterialInfo, which fluid quads leave null. */
    public static final class MaterialInfo {}
}
