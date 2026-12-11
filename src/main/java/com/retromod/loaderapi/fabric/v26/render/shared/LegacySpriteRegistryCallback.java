/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.render.shared;

/** The old textures v0 {@code ClientSpriteRegistryCallback}, erased so every mod shares one type. */
@FunctionalInterface
public interface LegacySpriteRegistryCallback {
    // Named for this type alone, so one class can implement several shared callback types.
    void registerLegacySprites(Object atlas, Object registry);
}
