/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.sdl;

/** Stands in for {@code SDLInit}: the fake main thread is SDL's main thread. */
public final class FakeSdlInit {
    public static boolean SDL_IsMainThread() {
        return Thread.currentThread() == SdlFakeState.mainThread;
    }
}
