/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.quads;

/** The upward unit normal. */
public class FakeUp implements FakeVec3 {
    public float x() { return 0; }

    public float y() { return 1; }

    public float z() { return 0; }
}
