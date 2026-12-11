/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.client.render.fluid;

import com.mojang.blaze3d.vertex.VertexConsumer;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.joml.Vector3fc;

/** 26.x's fluid output in either shape: a vertex builder per section layer up to 26.3, whole quads from 26.4 on. */
final class LegacyFluidOutputs {

    private static final int QUAD = 4;
    // 26.4 replaced Output.getBuilder with put, and quads pack their texture coordinates with UVPair. Each is reached
    // through a handle, so no class copied into a mod names a member another host lacks.
    private static final MethodHandle GET_BUILDER = outputMember("getBuilder",
            MethodType.methodType(VertexConsumer.class, ChunkSectionLayer.class));
    private static final MethodHandle PUT = outputMember("put", MethodType.methodType(void.class, ChunkSectionLayer.class,
            float.class, float.class, float.class, BakedQuad.class, int.class, int.class, int.class));
    private static final MethodHandle PACK = uvMember("pack", MethodType.methodType(long.class, float.class, float.class));
    private static final MethodHandle UNPACK_U = uvMember("unpackU", MethodType.methodType(float.class, long.class));
    private static final MethodHandle UNPACK_V = uvMember("unpackV", MethodType.methodType(float.class, long.class));

    private LegacyFluidOutputs() {}

    /** Whether the host's fluid output takes whole quads, as 26.4's does. */
    static boolean takesQuads() {
        return PUT != null;
    }

    /** The consumer an old draw writes one layer into: the host's builder, or on 26.4 a writer that passes whole quads on. */
    static VertexConsumer builder(FluidRenderer.Output output, ChunkSectionLayer layer, BlockPos pos) {
        if (PUT != null) return new LegacyFluidQuadWriter(output, layer, pos);
        try {
            return (VertexConsumer) GET_BUILDER.invoke(output, layer);
        } catch (Throwable failure) {
            throw rethrow(failure);
        }
    }

    /** {@code output.put(layer, x, y, z, quad, color, shade, light)} on 26.4. */
    static void put(FluidRenderer.Output output, ChunkSectionLayer layer, float x, float y, float z, BakedQuad quad, int color, int shade,
            int light) {
        try {
            PUT.invoke(output, layer, x, y, z, quad, color, shade, light);
        } catch (Throwable failure) {
            throw rethrow(failure);
        }
    }

    /** Writes a 26.4 fluid quad into an old consumer as four vertices, with the shade in the color as old fluid vertices had it. */
    static void writeQuad(VertexConsumer out, float x, float y, float z, BakedQuad quad, int color, int shade, int light) {
        int argb = shaded(color, shade);
        Direction face = quad.direction();
        for (int vertex = 0; vertex < QUAD; vertex++) {
            Vector3fc position = quad.position(vertex);
            long uv = quad.packedUV(vertex);
            out.addVertex(x + position.x(), y + position.y(), z + position.z());
            out.setColor(argb);
            out.setUv(u(uv), v(uv));
            out.setUv2(light & 0xFFFF, light >>> 16);
            if (face != null) out.setNormal(face.getStepX(), face.getStepY(), face.getStepZ());
        }
    }

    /** A 26.4 fluid quad with its texture coordinates moved from the stand-in sprite that holds its center onto the own one. */
    static BakedQuad swapSprites(BakedQuad quad, TextureAtlasSprite[] from, TextureAtlasSprite[] to) {
        float[] us = new float[QUAD];
        float[] vs = new float[QUAD];
        float centerU = 0, centerV = 0;
        for (int vertex = 0; vertex < QUAD; vertex++) {
            long uv = quad.packedUV(vertex);
            us[vertex] = u(uv);
            vs[vertex] = v(uv);
            centerU += us[vertex];
            centerV += vs[vertex];
        }
        int sprite = LegacyFluidQuads.spriteHolding(from, to, centerU / QUAD, centerV / QUAD);
        if (sprite < 0) return quad;
        long[] moved = new long[QUAD];
        for (int vertex = 0; vertex < QUAD; vertex++) {
            moved[vertex] = pack(LegacyFluidQuads.moveU(from[sprite], to[sprite], us[vertex]),
                    LegacyFluidQuads.moveV(from[sprite], to[sprite], vs[vertex]));
        }
        return new BakedQuad(quad.position(0), quad.position(1), quad.position(2), quad.position(3), moved[0], moved[1], moved[2],
                moved[3], quad.direction(), quad.materialInfo());
    }

    static long pack(float u, float v) {
        try {
            return (long) PACK.invoke(u, v);
        } catch (Throwable failure) {
            throw rethrow(failure);
        }
    }

    static float u(long packed) {
        try {
            return (float) UNPACK_U.invoke(packed);
        } catch (Throwable failure) {
            throw rethrow(failure);
        }
    }

    static float v(long packed) {
        try {
            return (float) UNPACK_V.invoke(packed);
        } catch (Throwable failure) {
            throw rethrow(failure);
        }
    }

    // 26.4 keeps the shade apart from the color; an old consumer expects it multiplied in, alpha untouched.
    private static int shaded(int argb, int shade) {
        int red = (argb >>> 16 & 0xFF) * shade / 255;
        int green = (argb >>> 8 & 0xFF) * shade / 255;
        int blue = (argb & 0xFF) * shade / 255;
        return argb & 0xFF000000 | red << 16 | green << 8 | blue;
    }

    private static MethodHandle outputMember(String name, MethodType type) {
        try {
            return MethodHandles.publicLookup().findVirtual(FluidRenderer.Output.class, name, type);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError absent) {
            return null;
        }
    }

    // UVPair sits beside BakedQuad in the game, so the quad's loader finds it.
    private static MethodHandle uvMember(String name, MethodType type) {
        try {
            Class<?> uvPair = Class.forName("net.minecraft.client.model.geom.builders.UVPair", false, BakedQuad.class.getClassLoader());
            return MethodHandles.publicLookup().findStatic(uvPair, name, type);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError absent) {
            return null;
        }
    }

    private static RuntimeException rethrow(Throwable failure) {
        if (failure instanceof RuntimeException runtime) return runtime;
        if (failure instanceof Error error) throw error;
        return new IllegalStateException(failure);
    }
}
