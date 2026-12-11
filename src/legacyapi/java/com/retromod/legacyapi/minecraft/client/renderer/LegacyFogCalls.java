/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer;

import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;

/** 26.3's fog setup on 26.4, whose caller now says whether a boss darkens the world. */
public final class LegacyFogCalls {

    private LegacyFogCalls() {}

    /** {@code fog.setupFog(camera, distance, delta, darkening, level)}: 26.3 asked the boss bar itself, as the game still does. */
    public static FogData setupFog(FogRenderer fog, Camera camera, int renderDistance, DeltaTracker delta, float darkening,
            ClientLevel level) {
        Minecraft minecraft = Minecraft.getInstance();
        boolean bossFog = minecraft.gui != null && minecraft.gui.hud.getBossOverlay().shouldCreateWorldFog();
        return fog.setupFog(camera, renderDistance, delta, darkening, level, bossFog);
    }
}
