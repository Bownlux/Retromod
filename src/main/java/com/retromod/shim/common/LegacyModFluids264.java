/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.shim.neoforge.LegacyFlowingFluidAdapter;

/** Keeps a mod's own fluid classes from 26.3 and earlier working on 26.4, which builds a fluid from settings and keeps both forms in it. */
public final class LegacyModFluids264 {

    static final String MATERIAL = "net/minecraft/world/level/material/";
    static final String FLUID = MATERIAL + "Fluid";
    static final String FLOWING_FLUID = MATERIAL + "FlowingFluid";
    static final String REBUILT = RebuiltApiClasses.ROOT + "minecraft/world/level/material/";
    static final String FLOWING_BASE = REBUILT + "LegacyFlowingFluidBase264";
    static final String FLUID_BASE = REBUILT + "LegacyFluidBase264";

    private LegacyModFluids264() {}

    /** Registers the repairs; the 26.4 shim calls this, so 26.3 and older hosts keep their fluid classes. */
    public static void register(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, FLOWING_BASE);
        RebuiltApiClasses.registerTree(t, FLUID_BASE);
        // An old fluid class calls the no-argument constructor 26.4 removed. A mixin keeps its superclass, which
        // Mixin checks against its target's, and its constructor never runs.
        t.registerSuperclassRebaseSkippingMixins(FLOWING_FLUID, FLOWING_BASE);
        t.registerSuperclassRebaseSkippingMixins(FLUID, FLUID_BASE);
        // Its per-form overrides, its added level property and its old bucket getter take 26.4's forms.
        LegacyFlowingFluidAdapter.register(t);
        // Water and lava are one fluid each now, holding the source and flowing forms the old nested classes were.
        for (String fluid : new String[] {"WaterFluid", "LavaFluid"}) {
            t.registerClassRedirect(MATERIAL + fluid + "$Source", MATERIAL + fluid);
            t.registerClassRedirect(MATERIAL + fluid + "$Flowing", MATERIAL + fluid);
        }
    }
}
