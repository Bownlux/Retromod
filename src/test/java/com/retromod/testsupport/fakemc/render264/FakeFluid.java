/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.render264;

/** Stands in for Fluid, named for the test. */
public class FakeFluid {
    private final String name;

    public FakeFluid(String name) {
        this.name = name;
    }

    @Override
    public String toString() {
        return name;
    }
}
