/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.fluids;

/** Stands in for Minecraft's {@code Fluid}. */
public class FakeFluid {
    public final boolean lighterThanAir;

    public FakeFluid(boolean lighterThanAir) {
        this.lighterThanAir = lighterThanAir;
    }
}
