/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.fluids;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.neoforge.transfer.fluid.FluidResource;

/** NeoForge 26.3's fluid type and fluid state forms of reads and hooks that NeoForge 26.4 names by fluid holder. */
public final class LegacyFluidHolders264 {

    private LegacyFluidHolders264() {}

    /** {@code resource.getFluidType()}: the old type of the resource's fluid. */
    public static LegacyFluidType getFluidType(FluidResource resource) {
        return LegacyFluidTypes.forFluid(resource.getFluid());
    }

    /** {@code resource.is(type)}: whether the resource's fluid has that old type. */
    public static boolean is(FluidResource resource, LegacyFluidType type) {
        return getFluidType(resource) == type;
    }

    /** The holder 26.4's boat hook takes for the fluid a 26.3 call passed as a state. */
    public static Holder<Fluid> holder(FluidState state) {
        return BuiltInRegistries.FLUID.wrapAsHolder(state.getType());
    }

    /** The state a 26.3 boat override expects for the fluid 26.4 names by holder. */
    public static FluidState state(Holder<Fluid> fluid) {
        return fluid.value().defaultFluidState();
    }
}
