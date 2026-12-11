/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.client.render.fluid;

import net.fabricmc.fabric.api.client.render.fluid.v1.FluidRenderHandler;
import net.fabricmc.fabric.api.client.render.fluid.v1.FluidRenderingRegistry;
import net.minecraft.client.renderer.block.FluidModel;
import net.minecraft.world.level.material.Fluid;

/** The still and flowing pair forms of {@code FluidRenderingRegistry.register} that 26.4 removed, as one registration per fluid. */
public final class LegacyFluidRenderingRegistry264 {

    private LegacyFluidRenderingRegistry264() {}

    /** {@code FluidRenderingRegistry.register(still, flowing, model)}: both fluids get the model. */
    public static void register(Fluid still, Fluid flowing, FluidModel.Unbaked model) {
        FluidRenderingRegistry.register(still, model);
        FluidRenderingRegistry.register(flowing, model);
    }

    /** {@code FluidRenderingRegistry.register(still, flowing, model, handler)}: both fluids get the model and the handler. */
    public static void register(Fluid still, Fluid flowing, FluidModel.Unbaked model, FluidRenderHandler handler) {
        FluidRenderingRegistry.register(still, model, handler);
        FluidRenderingRegistry.register(flowing, model, handler);
    }
}
