/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.fluids;

/** Stands in for 26.x's {@code FluidVariantRendering}: one handler for every fluid. */
public final class FakeVariantRendering {
    public static FakeVariantHandler handler;

    private FakeVariantRendering() {}

    public static FakeVariantHandler getHandlerOrDefault(FakeFluid fluid) {
        return handler;
    }
}
