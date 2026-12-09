/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer.texture;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.TextureContents;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.IOException;

/** 26.3's ReloadableTexture: contents loaded from resources on each reload and applied to the GPU. */
public abstract class LegacyReloadableTexture extends LegacyAbstractTexture {

    private final Identifier resourceId;

    public LegacyReloadableTexture(Identifier resourceId) {
        this.resourceId = resourceId;
    }

    public Identifier resourceId() {
        return resourceId;
    }

    public abstract TextureContents loadContents(ResourceManager manager) throws IOException;

    public void apply(TextureContents contents) {
        doLoad(contents.image());
    }

    protected void doLoad(NativeImage image) {
        adopt(TextureResources.from2dImage(resourceId::toString, image));
    }

    // The sampler now comes with the texture's resources.
    protected void setSampler(TextureContents contents) {}
}
