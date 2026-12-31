/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer.rendertype;

import net.minecraft.client.renderer.rendertype.RenderSetup;

/** The 26.1 render setup builder's {@code bufferSize(int)}, which 26.2 removed when it stopped sizing buffers per render type. */
public final class LegacyRenderSetups {

    private LegacyRenderSetups() {}

    /** {@code builder.bufferSize(size)}: the size was only a starting capacity, and 26.2 and newer grow every buffer as it fills. */
    public static RenderSetup.RenderSetupBuilder bufferSize(RenderSetup.RenderSetupBuilder builder, int size) {
        return builder;
    }
}
