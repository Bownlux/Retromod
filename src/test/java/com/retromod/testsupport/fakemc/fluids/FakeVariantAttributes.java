/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.fluids;

/** Stands in for Fabric API's {@code FluidVariantAttributes}. */
public final class FakeVariantAttributes {
    private FakeVariantAttributes() {}

    public static boolean isLighterThanAir(FakeVariant variant) {
        return variant.getFluid().lighterThanAir;
    }
}
