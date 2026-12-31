/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.lwjgl;

import org.lwjgl.sdl.SDLKeyboard;
import org.lwjgl.sdl.SDLVideo;

import java.util.Map;

/** GLFW's key name, key scancode and current context calls, answered by the SDL that replaced GLFW on 26.3 and newer. */
public final class LegacyGlfw {

    // GLFW_KEY_UNKNOWN, which tells glfwGetKeyName to name the key by its scancode.
    static final int UNKNOWN_KEY = -1;
    // An SDL keycode with this bit names a key by its scancode, because the key types no character.
    static final int SCANCODE_MASK = 1 << 30;
    // SDL's extended keys, such as media keys, type no character either.
    static final int EXTENDED_MASK = 1 << 29;
    private static final short NO_MODIFIERS = 0;

    // GLFW names the keypad keys after the character they type, while SDL gives them scancode keycodes. Keys are SDL scancodes.
    // 26.3 and newer number GLFW's keypad decimal key as SDL's KP_DECIMAL (220), so it is named here beside KP_PERIOD (99).
    private static final Map<Integer, String> KEYPAD = Map.ofEntries(
            Map.entry(84, "/"), Map.entry(85, "*"), Map.entry(86, "-"), Map.entry(87, "+"),
            Map.entry(89, "1"), Map.entry(90, "2"), Map.entry(91, "3"), Map.entry(92, "4"), Map.entry(93, "5"),
            Map.entry(94, "6"), Map.entry(95, "7"), Map.entry(96, "8"), Map.entry(97, "9"), Map.entry(98, "0"),
            Map.entry(99, "."), Map.entry(103, "="), Map.entry(220, "."));

    private LegacyGlfw() {}

    /** {@code GLFW.glfwGetKeyName(key, scancode)}: the character the key types without modifiers, or null for none. */
    public static String glfwGetKeyName(int key, int scancode) {
        // On 26.3 and newer a key code is SDL's scancode for the key, so the layout answers for it directly.
        if (key >= 0) return nameOfScancode(key);
        if (key != UNKNOWN_KEY || scancode <= 0) return null;
        // The scancode an old mod holds is a key event's keycode, Retromod's stand-in for GLFW's, so it goes back to its key first.
        return nameOfScancode(SDLKeyboard.SDL_GetScancodeFromKey(scancode, null));
    }

    /** {@code glfwGetKeyName} for a key the mod wrote as a GLFW constant, already translated: named by the key alone, or null. */
    public static String glfwGetKeyNameOfConstant(int key, int scancode) {
        // A constant the host has no number for translates to the unknown key, 0 or -1, which must not fall back to naming the scancode.
        return key >= 0 ? nameOfScancode(key) : null;
    }

    /** {@code GLFW.glfwGetKeyScancode(key)}: the keycode this key's events carry, Retromod's stand-in for GLFW's scancode; -1 for none. */
    public static int glfwGetKeyScancode(int key) {
        if (key < 0) return -1;
        // Key events take their keycode the same way, with SDL's keycode options applied.
        int keycode = SDLKeyboard.SDL_GetKeyFromScancode(key, NO_MODIFIERS, true);
        return keycode == 0 ? -1 : keycode;
    }

    /** {@code GLFW.glfwGetCurrentContext()}: the SDL window whose OpenGL context is current on this thread, as Window.handle() names it. */
    public static long glfwGetCurrentContext() {
        // Off the render thread and on the Vulkan backend no context is current, which GLFW also answered with 0.
        return SDLVideo.SDL_GL_GetCurrentWindow();
    }

    /** The character the key at an SDL scancode types on the current layout without modifiers, or null. */
    private static String nameOfScancode(int scancode) {
        if (scancode <= 0) return null;
        return nameOfKeycode(SDLKeyboard.SDL_GetKeyFromScancode(scancode, NO_MODIFIERS, false));
    }

    /** GLFW's name for an SDL keycode: the character it types, the keypad's own characters, or null for a key that types none. */
    static String nameOfKeycode(int keycode) {
        if ((keycode & SCANCODE_MASK) != 0) return KEYPAD.get(keycode & ~SCANCODE_MASK);
        if ((keycode & EXTENDED_MASK) != 0 || !Character.isValidCodePoint(keycode)) return null;
        // GLFW leaves out the keys that type a space or a control character, such as Space, Tab, Return and Delete.
        if (keycode <= ' ' || Character.isISOControl(keycode) || Character.isWhitespace(keycode)) return null;
        return new String(Character.toChars(keycode));
    }
}
