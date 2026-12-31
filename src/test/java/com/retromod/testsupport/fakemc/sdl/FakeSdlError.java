/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.sdl;

/** Stands in for {@code SDLError}. */
public final class FakeSdlError {
    public static String SDL_GetError() {
        return "fake dialog failure";
    }
}
