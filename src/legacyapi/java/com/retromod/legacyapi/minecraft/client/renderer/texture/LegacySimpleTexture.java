/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer.texture;

import net.minecraft.client.renderer.texture.TextureContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.IOException;

/** 26.3's SimpleTexture: an image file from the resource packs, read under its own id. */
public class LegacySimpleTexture extends LegacyReloadableTexture {

    public LegacySimpleTexture(Identifier resourceId) {
        super(resourceId);
    }

    @Override
    public TextureContents loadContents(ResourceManager manager) throws IOException {
        return TextureContents.load(manager, resourceId());
    }
}
