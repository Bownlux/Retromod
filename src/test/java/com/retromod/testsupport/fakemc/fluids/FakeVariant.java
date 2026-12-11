/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.fluids;

/** Stands in for Fabric API's {@code FluidVariant}. */
public interface FakeVariant {
    FakeFluid getFluid();
}
