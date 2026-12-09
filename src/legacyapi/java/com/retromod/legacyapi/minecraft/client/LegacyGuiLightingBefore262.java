/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client;

import com.mojang.blaze3d.platform.Lighting;
import net.minecraft.client.Minecraft;
import org.joml.Vector3f;

/** The GUI 3D lighting call on 1.21.11 and 26.1, whose game renderer names its lighting getLighting() before 26.2 renamed it. */
public final class LegacyGuiLightingBefore262 {

    private LegacyGuiLightingBefore262() {}

    /** {@code RenderSystem.setupGui3DDiffuseLighting(light0, light1)}: the game's own lighting for 3D items in a screen. */
    public static void setupGui3DDiffuseLighting(Vector3f light0, Vector3f light1) {
        Minecraft.getInstance().gameRenderer.getLighting().setupFor(Lighting.Entry.ITEMS_3D);
    }
}
