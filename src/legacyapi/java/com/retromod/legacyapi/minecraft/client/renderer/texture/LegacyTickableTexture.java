/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer.texture;

/** 26.3's TickableTexture (1.21.1's Tickable), which 26.4 removed with the texture manager's tick. */
public interface LegacyTickableTexture {

    void tick();
}
