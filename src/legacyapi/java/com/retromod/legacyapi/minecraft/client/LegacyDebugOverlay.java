/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.components.DebugScreenOverlay;

/** Minecraft 1.20.1's {@code options.renderDebug} on the hosts whose debug overlay keeps the switch, such as 1.21.1. */
public final class LegacyDebugOverlay {

    private LegacyDebugOverlay() {}

    /** A read of {@code options.renderDebug}: whether the debug screen shows. */
    public static boolean renderDebug(Options options) {
        return Minecraft.getInstance().getDebugOverlay().showDebugScreen();
    }

    /** A write of {@code options.renderDebug}: the overlay only toggles, so it toggles when the state differs. */
    public static void setRenderDebug(Options options, boolean visible) {
        DebugScreenOverlay overlay = Minecraft.getInstance().getDebugOverlay();
        if (overlay.showDebugScreen() != visible) overlay.toggleOverlay();
    }
}
