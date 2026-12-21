/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.render.shared;

/** The old renderer registries v1 {@code EntityRendererRegistry.Context} an old factory receives, for every mod. */
public interface LegacyEntityRendererContext {

    /** Old {@code getResourceManager()}. */
    Object legacyResourceManager();

    /** Old {@code getTextureManager()}. */
    Object legacyTextureManager();
}
