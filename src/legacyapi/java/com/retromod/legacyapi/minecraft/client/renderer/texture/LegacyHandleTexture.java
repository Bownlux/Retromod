/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer.texture;

import net.minecraft.client.renderer.texture.TextureHandle;

/** A host texture seen through the old AbstractTexture getters; the host owns it, so closing it does nothing. */
final class LegacyHandleTexture extends LegacyAbstractTexture {

    private final TextureHandle handle;

    LegacyHandleTexture(TextureHandle handle) {
        this.handle = handle;
        this.textureView = handle.textureView();
        this.sampler = handle.sampler();
    }

    @Override
    protected void prepare() {
        // The host may recreate the texture on a reload; read its current view each time.
        textureView = handle.textureView();
        sampler = handle.sampler();
    }

    @Override
    protected void releaseTextures() {
        textureView = null;
    }
}
