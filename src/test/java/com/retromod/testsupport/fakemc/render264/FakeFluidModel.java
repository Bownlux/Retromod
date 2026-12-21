/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.render264;

/** Stands in for FluidModel. */
public final class FakeFluidModel {
    private FakeFluidModel() {}

    /** Stands in for FluidModel.Unbaked, named for the test. */
    public static final class Unbaked {
        private final String name;

        public Unbaked(String name) {
            this.name = name;
        }

        @Override
        public String toString() {
            return name;
        }
    }
}
