/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.resources.model;

import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.Direction;

/** The 26.1 and 26.2 quad material constructor on 26.3 and newer, which also take glint render types and a shade direction. */
public final class LegacyQuadMaterialInfos {

    private LegacyQuadMaterialInfos() {}

    /** {@code new MaterialInfo(sprite, layer, itemRenderType, tintIndex, shade, lightEmission)}. */
    public static BakedQuad.MaterialInfo materialInfo(TextureAtlasSprite sprite, ChunkSectionLayer layer, RenderType itemRenderType,
            int tintIndex, boolean shade, int lightEmission) {
        // The glint types follow the item type as the host's own factory picks them: by atlas, and by whether it blends.
        boolean blocks = sprite != null && TextureAtlas.LOCATION_BLOCKS.equals(sprite.atlasLocation());
        boolean translucent = itemRenderType != null && itemRenderType.hasBlending();
        RenderType glint = glintSheet(blocks, translucent);
        RenderType glintSpecial = glintSpecialSheet(blocks, translucent);
        // An unshaded quad is lit as brightly as an upward face, as the model migration writes "shade": false.
        Direction shadeDirection = shade ? null : Direction.UP;
        return new BakedQuad.MaterialInfo(sprite, layer, itemRenderType, glint, glintSpecial, tintIndex, shadeDirection, lightEmission);
    }

    private static RenderType glintSheet(boolean blocks, boolean translucent) {
        if (blocks) return translucent ? Sheets.translucentBlockItemGlintSheet() : Sheets.cutoutBlockItemGlintSheet();
        return translucent ? Sheets.translucentItemGlintSheet() : Sheets.cutoutItemGlintSheet();
    }

    private static RenderType glintSpecialSheet(boolean blocks, boolean translucent) {
        if (blocks) return translucent ? Sheets.translucentBlockItemGlintSpecialSheet() : Sheets.cutoutBlockItemGlintSpecialSheet();
        return translucent ? Sheets.translucentItemGlintSpecialSheet() : Sheets.cutoutItemGlintSpecialSheet();
    }
}
