package net.fabricmc.fabric.api.client.screen.v1;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;

/** The screen keyboard callbacks 26.x reshaped around KeyEvent, as Fabric API 26.x keeps them. */
public final class ScreenKeyboardEvents {
    private ScreenKeyboardEvents() {}

    @FunctionalInterface public interface AllowKeyPress { boolean allowKeyPress(Screen screen, KeyEvent event); }
    @FunctionalInterface public interface BeforeKeyPress { void beforeKeyPress(Screen screen, KeyEvent event); }
    @FunctionalInterface public interface AfterKeyPress { void afterKeyPress(Screen screen, KeyEvent event); }
    @FunctionalInterface public interface AllowKeyRelease { boolean allowKeyRelease(Screen screen, KeyEvent event); }
    @FunctionalInterface public interface BeforeKeyRelease { void beforeKeyRelease(Screen screen, KeyEvent event); }
    @FunctionalInterface public interface AfterKeyRelease { void afterKeyRelease(Screen screen, KeyEvent event); }
}
