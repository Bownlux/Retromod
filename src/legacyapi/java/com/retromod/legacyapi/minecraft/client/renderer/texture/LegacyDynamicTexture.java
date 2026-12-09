/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer.texture;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.TextureResources;

import java.util.function.Supplier;

/** 26.3's DynamicTexture: a texture drawn from pixels the mod edits, uploaded when first drawn and on each upload(). */
public class LegacyDynamicTexture extends LegacyAbstractTexture {

    private final Supplier<String> label;
    private NativeImage pixels;
    // 26.3 uploaded in the constructor; here the first draw does, so a texture made off the render thread still works.
    private boolean stale = true;

    public LegacyDynamicTexture(Supplier<String> label, NativeImage pixels) {
        this.label = label;
        this.pixels = pixels;
    }

    public LegacyDynamicTexture(Supplier<String> label, int width, int height, boolean clear) {
        this(label, new NativeImage(width, height, clear));
    }

    public LegacyDynamicTexture(String label, int width, int height, boolean clear) {
        this(() -> label, width, height, clear);
    }

    @Override
    protected void prepare() {
        if (stale || !hasResources()) upload();
    }

    public void upload() {
        if (pixels == null) return;
        adopt(TextureResources.from2dImage(label, pixels));
        stale = false;
    }

    public NativeImage getPixels() {
        return pixels;
    }

    public void setPixels(NativeImage replacement) {
        if (pixels != null && pixels != replacement) pixels.close();
        pixels = replacement;
        stale = true;
    }

    @Override
    public void close() {
        super.close();
        if (pixels != null) {
            pixels.close();
            pixels = null;
        }
    }
}
