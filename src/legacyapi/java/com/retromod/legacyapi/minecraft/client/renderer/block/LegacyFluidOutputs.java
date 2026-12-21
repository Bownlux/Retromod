/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer.block;

import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.function.Function;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.Direction;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/** 26.3's fluid output on 26.4, whose output takes whole baked quads where 26.3 handed out a vertex consumer per layer. */
public final class LegacyFluidOutputs {

    private static final int QUAD = 4;
    // Every part a vertex of 26.3's block format had to set before the next vertex began.
    private static final int POSITION = 1, COLOR = 2, UV = 4, LIGHT = 8, NORMAL = 16, WHOLE = 31;
    // 26.4 multiplies a fluid quad's color by its shade; 26.3's vertices carried the shade in their color already.
    private static final int FULL_SHADE = 255;

    private LegacyFluidOutputs() {}

    /** {@code output.getBuilder(layer)}: a consumer that turns each whole quad of old vertices into a baked quad for the output. */
    public static VertexConsumer getBuilder(FluidRenderer.Output output, ChunkSectionLayer layer) {
        return new Quads(output, layer);
    }

    /** An old output made from a function of the layer: each quad the renderer puts is written to that layer's consumer. */
    public static FluidRenderer.Output wrap(Function<ChunkSectionLayer, VertexConsumer> builders) {
        return new FluidRenderer.Output() {
            @Override
            public VertexConsumer getBuilder(ChunkSectionLayer layer) {
                return builders.apply(layer);
            }

            @Override
            public void put(ChunkSectionLayer layer, float x, float y, float z, BakedQuad quad, int color, int shade, int light) {
                writeQuad(builders.apply(layer), x, y, z, quad, color, shade, light);
            }
        };
    }

    /** Writes one baked fluid quad as four vertices of 26.3's block format, with the shade folded into the color. */
    static void writeQuad(VertexConsumer out, float x, float y, float z, BakedQuad quad, int color, int shade, int light) {
        int argb = shaded(color, shade);
        Direction facing = quad.direction();
        float normalX = facing == null ? 0 : facing.getStepX();
        float normalY = facing == null ? 1 : facing.getStepY();
        float normalZ = facing == null ? 0 : facing.getStepZ();
        for (int vertex = 0; vertex < QUAD; vertex++) {
            Vector3fc position = quad.position(vertex);
            long uv = quad.packedUV(vertex);
            out.addVertex(x + position.x(), y + position.y(), z + position.z());
            out.setColor(argb);
            out.setUv(UVPair.unpackU(uv), UVPair.unpackV(uv));
            out.setUv2(light & 0xFFFF, light >>> 16);
            out.setNormal(normalX, normalY, normalZ);
        }
    }

    // Each color channel times shade / 255, alpha kept.
    static int shaded(int argb, int shade) {
        if (shade >= FULL_SHADE) return argb;
        int red = (argb >>> 16 & 0xFF) * shade / FULL_SHADE;
        int green = (argb >>> 8 & 0xFF) * shade / FULL_SHADE;
        int blue = (argb & 0xFF) * shade / FULL_SHADE;
        return argb & 0xFF000000 | red << 16 | green << 8 | blue;
    }

    /** Collects old block-format vertices and puts every four of them on the output as one baked quad. */
    static final class Quads implements VertexConsumer {
        private final FluidRenderer.Output output;
        private final ChunkSectionLayer layer;
        private final float[][] positions = new float[QUAD][3];
        private final long[] uvs = new long[QUAD];
        private final int[] parts = new int[QUAD];
        private int color;
        private int light;
        private float normalX, normalY = 1, normalZ;
        private int vertex = -1;

        Quads(FluidRenderer.Output output, ChunkSectionLayer layer) {
            this.output = output;
            this.layer = layer;
        }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            // A fourth vertex that never set every part still ends its quad when the next one begins.
            if (vertex == QUAD - 1) put();
            vertex++;
            positions[vertex][0] = x;
            positions[vertex][1] = y;
            positions[vertex][2] = z;
            parts[vertex] = POSITION;
            return this;
        }

        @Override
        public VertexConsumer setColor(int red, int green, int blue, int alpha) {
            return setColor((alpha & 0xFF) << 24 | (red & 0xFF) << 16 | (green & 0xFF) << 8 | blue & 0xFF);
        }

        @Override
        public VertexConsumer setColor(int argb) {
            // 26.4 takes one color for the whole quad, the first vertex's, as 26.3's fluids colored every corner alike.
            if (vertex == 0) color = argb;
            return set(COLOR);
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            if (vertex >= 0) uvs[vertex] = UVPair.pack(u, v);
            return set(UV);
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            // Fluids drew no overlay.
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            if (vertex == 0) light = (u & 0xFFFF) | v << 16;
            return set(LIGHT);
        }

        @Override
        public VertexConsumer setUv3(float u, float v) {
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            if (vertex == 0) {
                normalX = x;
                normalY = y;
                normalZ = z;
            }
            return set(NORMAL);
        }

        @Override
        public VertexConsumer setLineWidth(float width) {
            return this;
        }

        // Marks a part of the current vertex set, and puts the quad once its fourth vertex is whole.
        private VertexConsumer set(int part) {
            if (vertex < 0) return this;
            parts[vertex] |= part;
            if (vertex == QUAD - 1 && parts[vertex] == WHOLE) put();
            return this;
        }

        // The positions stay relative to the section, as 26.3's were, so the quad sits at no extra offset.
        private void put() {
            Vector3f[] corners = new Vector3f[QUAD];
            for (int i = 0; i < QUAD; i++) corners[i] = new Vector3f(positions[i][0], positions[i][1], positions[i][2]);
            Direction facing = Direction.getApproximateNearest(normalX, normalY, normalZ);
            BakedQuad quad = new BakedQuad(corners[0], corners[1], corners[2], corners[3], uvs[0], uvs[1], uvs[2], uvs[3], facing, null);
            vertex = -1;
            output.put(layer, 0, 0, 0, quad, color, FULL_SHADE, light);
        }
    }
}
