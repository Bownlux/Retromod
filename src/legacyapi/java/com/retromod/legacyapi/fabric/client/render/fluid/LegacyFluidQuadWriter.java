/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.client.render.fluid;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.joml.Vector3f;

/** Turns an old fluid draw's vertices into the whole quads 26.4's fluid output takes, four vertices to a quad. */
final class LegacyFluidQuadWriter implements VertexConsumer {
    private static final int QUAD = 4;
    // Old fluid colors carry their shade already, so 26.4's separate shade stays at full.
    private static final int FULL_SHADE = 255;

    private final FluidRenderer.Output output;
    private final ChunkSectionLayer layer;
    // The block's corner in its section: quads hold positions relative to it, as 26.4's own fluid quads do.
    private final float originX, originY, originZ;
    private final float[] positions = new float[QUAD * 3];
    private final float[] uvs = new float[QUAD * 2];
    private final float[] normal = new float[3];
    private int count;
    private int color;
    private int light;
    private boolean hasNormal;

    LegacyFluidQuadWriter(FluidRenderer.Output output, ChunkSectionLayer layer, BlockPos pos) {
        this.output = output;
        this.layer = layer;
        originX = pos == null ? 0 : pos.getX() & 15;
        originY = pos == null ? 0 : pos.getY() & 15;
        originZ = pos == null ? 0 : pos.getZ() & 15;
    }

    /** Passes on the quad in progress once it has four vertices, and drops one with fewer. */
    void flush() {
        if (count == QUAD) {
            LegacyFluidOutputs.put(output, layer, originX, originY, originZ, quad(), color, FULL_SHADE, light);
        }
        count = 0;
    }

    @Override
    public VertexConsumer addVertex(float x, float y, float z) {
        if (count == QUAD) flush();
        if (count == 0) {
            // A quad has one color and one light in 26.4, so its first vertex's stand for all four.
            color = -1;
            light = 0;
            hasNormal = false;
        }
        positions[count * 3] = x - originX;
        positions[count * 3 + 1] = y - originY;
        positions[count * 3 + 2] = z - originZ;
        uvs[count * 2] = 0;
        uvs[count * 2 + 1] = 0;
        count++;
        return this;
    }

    @Override
    public VertexConsumer setColor(int red, int green, int blue, int alpha) {
        return setColor((alpha & 0xFF) << 24 | (red & 0xFF) << 16 | (green & 0xFF) << 8 | blue & 0xFF);
    }

    @Override
    public VertexConsumer setColor(int argb) {
        if (count == 1) color = argb;
        return this;
    }

    @Override
    public VertexConsumer setUv(float u, float v) {
        if (count == 0) return this;
        uvs[(count - 1) * 2] = u;
        uvs[(count - 1) * 2 + 1] = v;
        return this;
    }

    @Override
    public VertexConsumer setUv1(int u, int v) {
        return this;
    }

    @Override
    public VertexConsumer setUv2(int u, int v) {
        if (count == 1) light = (u & 0xFFFF) | v << 16;
        return this;
    }

    @Override
    public VertexConsumer setUv3(float u, float v) {
        return this;
    }

    @Override
    public VertexConsumer setNormal(float x, float y, float z) {
        if (count == 0 || hasNormal) return this;
        normal[0] = x;
        normal[1] = y;
        normal[2] = z;
        hasNormal = true;
        return this;
    }

    @Override
    public VertexConsumer setLineWidth(float width) {
        return this;
    }

    private BakedQuad quad() {
        long[] packed = new long[QUAD];
        for (int vertex = 0; vertex < QUAD; vertex++) packed[vertex] = LegacyFluidOutputs.pack(uvs[vertex * 2], uvs[vertex * 2 + 1]);
        return new BakedQuad(position(0), position(1), position(2), position(3), packed[0], packed[1], packed[2], packed[3], face(),
                null);
    }

    private Vector3f position(int vertex) {
        return new Vector3f(positions[vertex * 3], positions[vertex * 3 + 1], positions[vertex * 3 + 2]);
    }

    // The face the quad points to: its first normal, else the cross product of its diagonals.
    private Direction face() {
        if (hasNormal) return nearest(normal[0], normal[1], normal[2]);
        float ax = positions[6] - positions[0], ay = positions[7] - positions[1], az = positions[8] - positions[2];
        float bx = positions[9] - positions[3], by = positions[10] - positions[4], bz = positions[11] - positions[5];
        return nearest(ay * bz - az * by, az * bx - ax * bz, ax * by - ay * bx);
    }

    private static Direction nearest(float x, float y, float z) {
        float ax = Math.abs(x), ay = Math.abs(y), az = Math.abs(z);
        if (ay >= ax && ay >= az) return y >= 0 ? Direction.UP : Direction.DOWN;
        if (ax >= az) return x >= 0 ? Direction.EAST : Direction.WEST;
        return z >= 0 ? Direction.SOUTH : Direction.NORTH;
    }
}
