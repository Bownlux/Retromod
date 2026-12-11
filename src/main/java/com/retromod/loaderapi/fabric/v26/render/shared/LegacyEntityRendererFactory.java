/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.render.shared;

/** The old renderer registries v1 {@code EntityRendererRegistry.Factory}, erased so every mod shares one type. */
@FunctionalInterface
public interface LegacyEntityRendererFactory {
    // Named for this type alone, so one class can implement several shared callback types.
    Object createLegacyEntityRenderer(Object dispatcher, Object context);
}
