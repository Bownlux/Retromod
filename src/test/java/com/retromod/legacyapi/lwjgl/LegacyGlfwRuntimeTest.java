/*
 * Retromod: Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux
 */
package com.retromod.legacyapi.lwjgl;

import com.retromod.shim.common.LegacyGlfwBridge;
import com.retromod.testsupport.fakemc.sdl.SdlFakeHost;
import com.retromod.testsupport.fakemc.sdl.SdlFakeState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The rebuilt GLFW key calls answer from SDL's keyboard layout as GLFW answered from its own; the layout here is US. */
class LegacyGlfwRuntimeTest {

    private static final int SDL_A = 4;
    private static final int SDL_SEMICOLON = 51;
    private static final int SDL_SPACE = 44;
    private static final int SDL_RETURN = 40;
    private static final int SDL_LEFT_SHIFT = 225;
    private static final int SDL_KEYPAD_1 = 89;
    private static final int SDL_KEYPAD_ENTER = 88;
    private static final int SDL_KEYPAD_DIVIDE = 84;
    private static final int SDL_KEYPAD_MINUS = 86;
    private static final int SDL_KEYPAD_DECIMAL = 220;

    private Class<?> glfw;

    @BeforeEach
    void setUp() throws Exception {
        SdlFakeState.reset();
        glfw = new SdlFakeHost(List.of(LegacyGlfwBridge.KEYS)).type(LegacyGlfwBridge.KEYS);
    }

    @Test
    @DisplayName("a key that types a character is named by it, in lower case as GLFW named it")
    void printableKeysAreNamed() throws Exception {
        assertEquals("a", keyName(SDL_A, 0));
        assertEquals(";", keyName(SDL_SEMICOLON, 0));
    }

    @Test
    @DisplayName("a key that types no character has no name, as in GLFW")
    void otherKeysHaveNoName() throws Exception {
        assertNull(keyName(SDL_SPACE, 0), "GLFW does not name Space");
        assertNull(keyName(SDL_RETURN, 0), "Return types a control character");
        assertNull(keyName(SDL_LEFT_SHIFT, 0), "a modifier types nothing");
        assertNull(keyName(SDL_KEYPAD_ENTER, 0));
        assertNull(keyName(0, 0), "SDL's unknown key");
    }

    @Test
    @DisplayName("the keypad keys are named after the character they type, as GLFW named them")
    void keypadKeysAreNamed() throws Exception {
        assertEquals("1", keyName(SDL_KEYPAD_1, 0));
        assertEquals("/", keyName(SDL_KEYPAD_DIVIDE, 0));
    }

    @Test
    @DisplayName("GLFW_KEY_UNKNOWN names the key by the scancode an old mod holds, which is the key event's keycode")
    void unknownKeyUsesTheScancode() throws Exception {
        assertEquals("a", keyName(-1, 'a'));
        assertNull(keyName(-1, 0));
        assertNull(keyName(-2, 'a'), "only GLFW_KEY_UNKNOWN falls back to the scancode");
    }

    @Test
    @DisplayName("a key written as a GLFW constant is named by itself, and one the host has no number for has no name")
    void constantKeysAreNamedByThemselves() throws Exception {
        assertEquals("a", keyNameOfConstant(SDL_A, 0));
        assertEquals("/", keyNameOfConstant(SDL_KEYPAD_DIVIDE, 0), "GLFW_KEY_KP_DIVIDE, translated to SDL's keypad divide");
        assertEquals("-", keyNameOfConstant(SDL_KEYPAD_MINUS, 0), "GLFW_KEY_KP_SUBTRACT, translated to SDL's keypad minus");
        assertEquals(".", keyNameOfConstant(SDL_KEYPAD_DECIMAL, 'a'), "GLFW_KEY_KP_DECIMAL, which 26.3 numbers as SDL's KP_DECIMAL");
        assertNull(keyNameOfConstant(0, 'a'), "GLFW_KEY_F25 translates to the unknown key 0 and must not take the name of the scancode's key");
        assertNull(keyNameOfConstant(-1, 'a'), "nor to -1 when the host's unknown key could not be read");
        assertEquals("a", keyName(-1, 'a'), "the plain call still names GLFW_KEY_UNKNOWN by its scancode");
    }

    @Test
    @DisplayName("a key's scancode is the keycode its key event carries, and an unknown key has none")
    void scancodesAreKeyEventKeycodes() throws Exception {
        Method scancode = glfw.getMethod("glfwGetKeyScancode", int.class);
        assertEquals((int) 'a', scancode.invoke(null, SDL_A));
        assertEquals(SDL_KEYPAD_1 | 1 << 30, scancode.invoke(null, SDL_KEYPAD_1));
        assertEquals(-1, scancode.invoke(null, -1));
        assertEquals(-1, scancode.invoke(null, 0));
        assertEquals("a", keyName(-1, (Integer) scancode.invoke(null, SDL_A)), "a scancode names its key again");
    }

    @Test
    @DisplayName("the current context is the SDL window whose OpenGL context is current, and 0 without one")
    void currentContextIsTheSdlWindow() throws Exception {
        Method context = glfw.getMethod("glfwGetCurrentContext");
        assertEquals(0L, context.invoke(null));
        SdlFakeState.currentWindow = 0x7f00L;
        assertEquals(0x7f00L, context.invoke(null), "on the render thread this is Window.handle()");
    }

    private String keyName(int key, int scancode) throws Exception {
        return (String) glfw.getMethod("glfwGetKeyName", int.class, int.class).invoke(null, key, scancode);
    }

    private String keyNameOfConstant(int key, int scancode) throws Exception {
        return (String) glfw.getMethod("glfwGetKeyNameOfConstant", int.class, int.class).invoke(null, key, scancode);
    }
}
