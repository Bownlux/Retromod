/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.client.renderer;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.MutableQuadView;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadAtlas;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadView;
import net.fabricmc.fabric.api.client.renderer.v1.model.FabricBlockStateModel;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec2;
import org.joml.Vector3fc;

/** Old quad, atlas and model calls of Fabric API 1.16 to 1.21.11 that 26.x's renderer API dropped. */
public final class LegacyMeshCalls {

    // Ints per vertex in vanilla block vertex data: x, y, z, color, u, v, light and a packed normal.
    private static final int STRIDE = LegacyQuadViews.VANILLA_VERTEX_STRIDE;

    private LegacyMeshCalls() {}

    /** {@code emitter.fromVanilla(vertexData, startIndex)}: one quad of vanilla vertex data. */
    public static QuadEmitter fromVanilla(QuadEmitter emitter, int[] vertexData, int startIndex) {
        readVanilla(emitter, vertexData, startIndex);
        return emitter;
    }

    /** {@code fromVanilla(vertexData, startIndex)} where it returned the mutable view. */
    public static MutableQuadView fromVanilla(MutableQuadView quad, int[] vertexData, int startIndex) {
        readVanilla(quad, vertexData, startIndex);
        return quad;
    }

    /** The 1.16 form, {@code fromVanilla(vertexData, startIndex, isItem)}; item and block data have one layout. */
    public static QuadEmitter fromVanilla(QuadEmitter emitter, int[] vertexData, int startIndex, boolean isItem) {
        return fromVanilla(emitter, vertexData, startIndex);
    }

    /** The 1.16 form on the mutable view. */
    public static MutableQuadView fromVanilla(MutableQuadView quad, int[] vertexData, int startIndex, boolean isItem) {
        return fromVanilla(quad, vertexData, startIndex);
    }

    /** {@code quad.toVanilla(target, targetIndex)}: the quad as vanilla vertex data. */
    public static void toVanilla(QuadView quad, int[] target, int targetIndex) {
        Vector3fc face = quad.faceNormal();
        for (int vertex = 0; vertex < 4; vertex++) {
            int at = targetIndex + vertex * STRIDE;
            target[at] = Float.floatToRawIntBits(quad.x(vertex));
            target[at + 1] = Float.floatToRawIntBits(quad.y(vertex));
            target[at + 2] = Float.floatToRawIntBits(quad.z(vertex));
            target[at + 3] = swapRedBlue(quad.color(vertex));
            target[at + 4] = Float.floatToRawIntBits(quad.u(vertex));
            target[at + 5] = Float.floatToRawIntBits(quad.v(vertex));
            target[at + 6] = quad.lightmap(vertex);
            // A vertex without its own normal takes the face normal, as vanilla data always carries one.
            target[at + 7] = quad.hasNormal(vertex)
                    ? packNormal(quad.normalX(vertex), quad.normalY(vertex), quad.normalZ(vertex))
                    : packNormal(face.x(), face.y(), face.z());
        }
    }

    /** The 1.16 form, {@code toVanilla(spriteIndex, target, targetIndex, isItem)}. */
    public static void toVanilla(QuadView quad, int spriteIndex, int[] target, int targetIndex, boolean isItem) {
        toVanilla(quad, target, targetIndex);
    }

    /** {@code quad.spriteColor(spriteIndex, c0, c1, c2, c3)} on the mutable view; quads have one sprite. */
    public static MutableQuadView spriteColor(MutableQuadView quad, int spriteIndex, int c0, int c1, int c2, int c3) {
        return quad.color(c0, c1, c2, c3);
    }

    /** {@code quad.sprite(vertex, spriteIndex, uv)}. */
    public static MutableQuadView sprite(MutableQuadView quad, int vertexIndex, int spriteIndex, Vec2 uv) {
        return quad.uv(vertexIndex, uv.x, uv.y);
    }

    /** {@code emitter.sprite(vertex, spriteIndex, uv)}. */
    public static QuadEmitter sprite(QuadEmitter emitter, int vertexIndex, int spriteIndex, Vec2 uv) {
        emitter.uv(vertexIndex, uv.x, uv.y);
        return emitter;
    }

    /** {@code emitter.uvUnitSquare()} where it returned the emitter. */
    public static QuadEmitter uvUnitSquare(QuadEmitter emitter) {
        emitter.uvUnitSquare();
        return emitter;
    }

    /** {@code emitter.spriteUnitSquare(spriteIndex)}, the 1.20 name of {@code uvUnitSquare}. */
    public static QuadEmitter spriteUnitSquare(QuadEmitter emitter, int spriteIndex) {
        return uvUnitSquare(emitter);
    }

    /** {@code quad.diffuseShade(shade)} on 26.3 and newer, which shade a face by a direction and leave an upward one unshaded. */
    public static MutableQuadView diffuseShade(MutableQuadView quad, boolean shade) {
        invoke(SHADE_DIRECTION, quad, shade ? null : Direction.UP);
        return quad;
    }

    /** {@code emitter.diffuseShade(shade)} where it returned the emitter. */
    public static QuadEmitter diffuseShade(QuadEmitter emitter, boolean shade) {
        diffuseShade((MutableQuadView) emitter, shade);
        return emitter;
    }

    /** {@code quad.diffuseShade()}: false only for a quad shaded as an upward face. */
    public static boolean diffuseShade(QuadView quad) {
        return SHADE_DIRECTION_READ == null || invoke(SHADE_DIRECTION_READ, quad, null) != Direction.UP;
    }

    /** {@code QuadAtlas.of(id)}: the atlas by its texture location, else by its 26.x atlas id. */
    public static QuadAtlas quadAtlas(Identifier id) {
        QuadAtlas byLocation = QuadAtlas.ofLocation(id);
        return byLocation != null ? byLocation : QuadAtlas.ofId(id);
    }

    /** {@code model.particleSprite(level, pos, state)}, the sprite of the particle material 26.x names instead. */
    public static TextureAtlasSprite particleSprite(FabricBlockStateModel model, BlockAndTintGetter level, BlockPos pos,
            BlockState state) {
        var material = model.particleMaterial(level, pos, state);
        return material == null ? null : material.sprite();
    }

    // Vertex data from vanilla quads; normals are left to the host, which computes the face normal from the positions.
    private static void readVanilla(MutableQuadView quad, int[] data, int start) {
        for (int vertex = 0; vertex < 4; vertex++) {
            int at = start + vertex * STRIDE;
            quad.pos(vertex, Float.intBitsToFloat(data[at]), Float.intBitsToFloat(data[at + 1]), Float.intBitsToFloat(data[at + 2]));
            quad.color(vertex, swapRedBlue(data[at + 3]));
            quad.uv(vertex, Float.intBitsToFloat(data[at + 4]), Float.intBitsToFloat(data[at + 5]));
            quad.lightmap(vertex, data[at + 6]);
        }
    }

    // Vanilla stores a vertex color as ABGR and Fabric quads as ARGB; the swap is its own inverse.
    static int swapRedBlue(int color) {
        return (color & 0xFF00FF00) | (color >>> 16 & 0xFF) | (color & 0xFF) << 16;
    }

    // A unit normal as three signed bytes, the way vanilla packs it.
    static int packNormal(float x, float y, float z) {
        return ((int) (x * 127) & 0xFF) | ((int) (y * 127) & 0xFF) << 8 | ((int) (z * 127) & 0xFF) << 16;
    }

    // 26.3 replaced diffuseShade with shadeDirectionOverride. The rows that use these run on 26.3 and newer only, and the
    // handles keep every translated jar free of a member that 26.1 and 26.2 lack.
    private static final MethodHandle SHADE_DIRECTION = find(true);
    private static final MethodHandle SHADE_DIRECTION_READ = find(false);

    // The types are named inside the try, so a side without them gets no handle rather than a failed class.
    private static MethodHandle find(boolean setter) {
        try {
            return setter
                    ? MethodHandles.publicLookup().findVirtual(MutableQuadView.class, "shadeDirectionOverride",
                            MethodType.methodType(MutableQuadView.class, Direction.class))
                    : MethodHandles.publicLookup().findVirtual(QuadView.class, "shadeDirectionOverride",
                            MethodType.methodType(Direction.class));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError absent) {
            return null;
        }
    }

    private static Object invoke(MethodHandle handle, Object receiver, Direction argument) {
        if (handle == null) return null;
        try {
            return handle.type().parameterCount() == 1 ? handle.invoke(receiver) : handle.invoke(receiver, argument);
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Throwable unexpected) {
            throw new IllegalStateException(unexpected);
        }
    }
}
