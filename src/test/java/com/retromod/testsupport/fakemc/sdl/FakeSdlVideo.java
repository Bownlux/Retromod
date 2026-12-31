/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.sdl;

/** Stands in for {@code SDLVideo}: the window whose OpenGL context is current. */
public final class FakeSdlVideo {
    public static long SDL_GL_GetCurrentWindow() {
        return SdlFakeState.currentWindow;
    }
}
