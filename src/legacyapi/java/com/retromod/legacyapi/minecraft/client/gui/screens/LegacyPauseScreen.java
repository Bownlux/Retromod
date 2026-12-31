/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.gui.screens;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.reporting.DraftIconButton;

import java.lang.reflect.InvocationTargetException;
import java.util.List;

/** 26.3's {@code PauseScreen.disconnectButton} on 26.4, which adds that button to the screen without keeping it in a field. */
public final class LegacyPauseScreen {

    private LegacyPauseScreen() {}

    /** {@code screen.disconnectButton}: the pause menu's draft report button, the one 26.4 builds to disconnect; null until it is built. */
    public static Button disconnectButton(Screen screen) {
        for (Object child : children(screen)) {
            if (child instanceof DraftIconButton button) return button;
        }
        return null;
    }

    // Screen.children() is public on the host, and the compile-only stub leaves it out.
    private static List<?> children(Screen screen) {
        try {
            return (List<?>) screen.getClass().getMethod("children").invoke(screen);
        } catch (InvocationTargetException failed) {
            if (failed.getCause() instanceof RuntimeException runtime) throw runtime;
            throw new IllegalStateException(failed.getCause());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Retromod could not list the buttons of the pause screen on this Minecraft version", e);
        }
    }
}
