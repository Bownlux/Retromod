/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.client.model;

import com.retromod.legacyapi.forge.client.model.LegacyQuadMaterials;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.Direction;
import net.neoforged.neoforge.client.model.quad.BakedColors;
import net.neoforged.neoforge.client.model.quad.BakedNormals;
import org.joml.Vector3fc;

/** NeoForge 1.21.11's baked quad constructor on NeoForge 26.x, whose quads keep their normals and colors beside a material. */
public final class LegacyNeoBakedQuads {

    private LegacyNeoBakedQuads() {}

    /** {@code new BakedQuad(positions, packed uvs, tintIndex, direction, sprite, shade, lightEmission, normals, colors, ao)}. */
    public static BakedQuad create(Vector3fc position0, Vector3fc position1, Vector3fc position2, Vector3fc position3,
            long packedUV0, long packedUV1, long packedUV2, long packedUV3, int tintIndex, Direction direction,
            TextureAtlasSprite sprite, boolean shade, int lightEmission, BakedNormals normals, BakedColors colors,
            boolean ambientOcclusion) {
        // 26.x decides ambient occlusion per model part, so the quad's own flag has nowhere to go.
        return new BakedQuad(position0, position1, position2, position3, packedUV0, packedUV1, packedUV2, packedUV3,
                direction, LegacyQuadMaterials.create(sprite, tintIndex, shade, lightEmission), normals, colors);
    }
}
