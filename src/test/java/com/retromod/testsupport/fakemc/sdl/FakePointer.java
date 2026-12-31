/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.sdl;

/** Stands in for LWJGL's {@code Pointer}. */
public interface FakePointer {
    int POINTER_SIZE = Integer.parseInt("8");
}
