/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer.texture;

import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureResources;

/** A mod's atlas registered under an id other than its location, seen as an old texture; the atlas owns its GPU objects. */
final class LegacyAtlasTexture extends LegacyAbstractTexture {

    private final TextureAtlas atlas;

    LegacyAtlasTexture(TextureAtlas atlas) {
        this.atlas = atlas;
    }

    @Override
    protected void prepare() {
        // The atlas makes new resources each time it uploads, and has none before its first upload.
        TextureResources current = LegacyAtlases.resources(atlas);
        texture = current == null ? null : current.texture();
        textureView = current == null ? null : current.textureView();
        sampler = current == null ? null : current.sampler();
    }

    @Override
    protected void releaseTextures() {
        texture = null;
        textureView = null;
    }
}
