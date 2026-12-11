/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer.texture;

import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.retromod.shim.common.embedded.LegacyLog;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.TextureHandle;
import net.minecraft.client.renderer.texture.TextureResources;

/** 26.3's AbstractTexture, which 26.4 removed; it keeps the old fields and answers the texture handle 26.4 draws with. */
public abstract class LegacyAbstractTexture implements TextureHandle, AutoCloseable {

    private static final long TICK_NANOS = 50_000_000L;
    private static final int MAX_CATCH_UP = 20;

    // The old protected fields keep their names, because subclasses in old mods set them directly.
    protected GpuTexture texture;
    protected GpuTextureView textureView;
    protected GpuSampler sampler;
    // The resources a rebuilt subclass created, closed together when replaced.
    private TextureResources resources;
    // 26.4 has no texture tick, so an old tickable texture is ticked 20 times a second from the frames that draw it.
    private long lastTick;
    private boolean tickQueued;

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
        if (this instanceof LegacyTickableTexture) queueDueTicks();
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

    // The host asks for the view while it draws, so the ticks it is due go to the queue the game runs at the start of
    // its next frame, when no render pass is open for the upload a tick may make. submit would run them right here.
    private void queueDueTicks() {
        long now = System.nanoTime();
        // 26.3 ticked textures only while the level ran normally, so time a frozen level spends is not caught up.
        if (lastTick == 0 || !levelRunsNormally()) {
            lastTick = now;
            return;
        }
        if (tickQueued || now - lastTick < TICK_NANOS) return;
        tickQueued = true;
        Minecraft.getInstance().schedule(this::runDueTicks);
    }

    // No level (a menu) runs normally; a level frozen by /tick freeze or by a replay mod does not.
    private static boolean levelRunsNormally() {
        ClientLevel level = Minecraft.getInstance().level;
        return level == null || level.tickRateManager().runsNormally();
    }

    private void runDueTicks() {
        tickQueued = false;
        long due = (System.nanoTime() - lastTick) / TICK_NANOS;
        if (due <= 0) return;
        lastTick += due * TICK_NANOS;
        try {
            // A texture drawn again after a long pause catches up a second at most, as its frames only move on.
            for (long tick = 0; tick < Math.min(due, MAX_CATCH_UP); tick++) ((LegacyTickableTexture) this).tick();
        } catch (RuntimeException failed) {
            LegacyLog.warnOnce("texture tick " + getClass().getName(), "An old mod's animated texture " + getClass().getName()
                    + " failed to tick, so it may stop animating: " + failed);
        }
    }
}
