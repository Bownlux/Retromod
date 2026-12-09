/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;

/** Client calls 1.20.1 mods make, answered on the 1.20.2 to 1.21.11 shapes, before 26.1 renamed the drawing classes. */
public final class LegacyOlderClientCalls {

    private LegacyOlderClientCalls() {}

    /** {@code screen.renderBackground(graphics)} from 1.20.1: the host draws a screen's background itself, so this draws nothing more. */
    public static void renderBackground(Screen screen, GuiGraphics graphics) {
        // A second draw blurs twice, which 1.21.6 and newer refuse with "Can only blur once per frame".
    }
}
