/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.sdl;

/** Stands in for {@code SDL_DialogFileCallbackI}. */
public interface FakeDialogFileCallbackI {
    void invoke(long userdata, long filelist, int filter);
}
