/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.sdl;

/** Stands in for {@code SDLEvents}: counts the pumps and lets a dialog waiting for the first one answer. */
public final class FakeSdlEvents {
    public static void SDL_PumpEvents() {
        SdlFakeState.pumps.incrementAndGet();
        SdlFakeState.firstPump.countDown();
    }
}
