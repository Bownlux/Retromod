/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.render264;

import java.util.ArrayList;
import java.util.List;

/** Stands in for 26.4's FluidRenderingRegistry, which kept only the one-fluid forms; each call is recorded. */
public final class FakeFluidRegistry {
    public static final List<String> CALLS = new ArrayList<>();

    private FakeFluidRegistry() {}

    public static void register(FakeFluid fluid, FakeFluidModel.Unbaked model) {
        CALLS.add(fluid + " " + model);
    }

    public static void register(FakeFluid fluid, FakeFluidModel.Unbaked model, FakeFluidHandler handler) {
        CALLS.add(fluid + " " + model + " " + handler);
    }
}
