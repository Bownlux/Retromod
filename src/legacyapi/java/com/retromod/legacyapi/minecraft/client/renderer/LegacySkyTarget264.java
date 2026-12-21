/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SkyRenderer;

/** The sky renderer's own target, which 26.4 dropped: the sky now draws into the game renderer's main target each frame. */
public final class LegacySkyTarget264 {

    private LegacySkyTarget264() {}

    /** A read of the old {@code skyRenderer.renderTarget}: the main target 26.4 draws the sky into. */
    public static RenderTarget renderTarget(SkyRenderer sky) {
        return Minecraft.getInstance().gameRenderer.mainRenderTarget();
    }

    /** A write of it does nothing. */
    public static void setRenderTarget(SkyRenderer sky, RenderTarget target) {
        // 26.4 imports the game renderer's main target as the level's target every frame, so a mod that swaps that
        // target, as SecurityCraft's camera feed does, already gets the sky drawn into its frame.
    }
}
