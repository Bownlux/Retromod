/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer.texture;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.backend.common.BaseGpuTexture;
import com.mojang.renderpearl.backend.opengl.FrameBufferCache;

/** 26.3's GlTexture over a GL texture id a mod made itself; 26.4 made GlTexture private to its GL backend. */
public class LegacyGlTexture extends BaseGpuTexture {

    protected final int id;
    protected boolean closed;
    private int views;
    // The backend's own texture over the same id, made when the texture first reaches 26.4's device.
    private GpuTexture host;

    /** 26.3's constructor; the frame buffer cache is the device's own on 26.4, so the one passed here is not kept. */
    protected LegacyGlTexture(int usage, String label, GpuFormat format, int width, int height, int depthOrLayers,
            int mipLevels, int id, FrameBufferCache frameBufferCache) {
        super(usage, label, format, width, height, depthOrLayers, mipLevels);
        this.id = id;
    }

    public int glId() {
        return id;
    }

    public int fboMipLevel() {
        return 0;
    }

    @Override
    public boolean isClosed() {
        return closed;
    }

    /** Deletes the GL texture as 26.3 did, through the backend's texture when the game has seen this one. */
    @Override
    public void close() {
        if (closed) return;
        closed = true;
        if (host != null) host.close();
        else LegacyGlTextures.deleteTexture(id);
    }

    public void addViews() {
        views++;
    }

    public void removeViews() {
        views = Math.max(0, views - 1);
    }

    /** The texture 26.4's GL backend accepts for this one: its own GlTexture over the same id. */
    public GpuTexture hostTexture() {
        if (host == null) host = LegacyGlTextures.newHostTexture(this);
        return host;
    }

    // A game GlTexture, or another mod's old one, seen through this mod's class, for a mod that casts it to GlTexture.
    static final class HostView extends LegacyGlTexture {

        private final GpuTexture texture;

        HostView(GpuTexture texture, int id) {
            super(texture.usage(), texture.getLabel(), texture.getFormat(), texture.getWidth(0), texture.getHeight(0),
                    texture.getDepthOrLayers(), texture.getMipLevels(), id, null);
            this.texture = texture;
        }

        @Override
        public int getWidth(int mipLevel) {
            return texture.getWidth(mipLevel);
        }

        @Override
        public int getHeight(int mipLevel) {
            return texture.getHeight(mipLevel);
        }

        @Override
        public boolean isClosed() {
            return texture.isClosed();
        }

        @Override
        public void close() {
            texture.close();
        }

        @Override
        public GpuTexture hostTexture() {
            return LegacyGlTextures.backendTexture(texture);
        }
    }
}
