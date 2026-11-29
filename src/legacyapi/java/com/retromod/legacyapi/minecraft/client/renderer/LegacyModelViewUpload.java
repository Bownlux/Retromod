/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer;

import com.mojang.blaze3d.systems.RenderSystem;

/** Minecraft 1.20.1's {@code RenderSystem.applyModelViewMatrix()} on the 1.20.5 to 1.21.1 hosts that still upload the matrix there. */
public final class LegacyModelViewUpload {

    private LegacyModelViewUpload() {}

    /** Puts the old stack's top in the game's model-view stack, then lets the game upload it, so the next draws use it. */
    public static void apply() {
        LegacyModelView.copyToGame();
        RenderSystem.applyModelViewMatrix();
    }
}
