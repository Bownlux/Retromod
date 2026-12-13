/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer.texture;

import net.minecraft.client.renderer.texture.TextureAtlasSprite;

/** The 1.17 to 1.19.2 sprite animation ticker on 26.4, whose atlases animate their own sprites. */
public final class LegacySpriteTickers {

    // Ticking it does nothing, since the atlas manager already advances every animated sprite.
    private static final LegacyTickableTexture NONE = () -> {};

    private LegacySpriteTickers() {}

    /** {@code sprite.getAnimation()}: a ticker that leaves the animation to the game. */
    public static LegacyTickableTexture animationTicker(TextureAtlasSprite sprite) {
        return NONE;
    }
}
