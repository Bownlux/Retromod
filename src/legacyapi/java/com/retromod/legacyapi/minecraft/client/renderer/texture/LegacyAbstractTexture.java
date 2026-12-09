/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer.texture;

import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.renderer.texture.TextureHandle;
import net.minecraft.client.renderer.texture.TextureResources;

/** 26.3's AbstractTexture, which 26.4 removed; it keeps the old fields and answers the texture handle 26.4 draws with. */
public abstract class LegacyAbstractTexture implements TextureHandle, AutoCloseable {

    // The old protected fields keep their names, because subclasses in old mods set them directly.
    protected GpuTexture texture;
    protected GpuTextureView textureView;
    protected GpuSampler sampler;
    // The resources a rebuilt subclass created, closed together when replaced.
    private TextureResources resources;

    protected LegacyAbstractTexture() {}

    public GpuTexture getTexture() {
        prepare();
        return texture;
    }

    public GpuTextureView getTextureView() {
        prepare();
        return textureView;
    }

    public GpuSampler getSampler() {
        prepare();
        return sampler;
    }

    @Override
    public GpuTextureView textureView() {
        return getTextureView();
    }

    @Override
    public GpuSampler sampler() {
        return getSampler();
    }

    /** Creates GPU objects a rebuilt subclass makes on first use; a subclass that sets the fields itself needs nothing. */
    protected void prepare() {}

    /** Whether the GPU objects exist. */
    protected boolean hasResources() {
        return textureView != null;
    }

    /** Takes over freshly created resources, closing the ones they replace. */
    protected void adopt(TextureResources created) {
        releaseTextures();
        resources = created;
        texture = created.texture();
        textureView = created.textureView();
        sampler = created.sampler();
    }

    protected void releaseTextures() {
        if (resources != null) {
            resources.close();
            resources = null;
        } else {
            // A subclass that made its own GPU objects owns them, as on 26.3.
            if (textureView != null) textureView.close();
            if (texture != null) texture.close();
        }
        texture = null;
        textureView = null;
    }

    @Override
    public void close() {
        releaseTextures();
    }
}
