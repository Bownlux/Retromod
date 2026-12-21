/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.transfer;

import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariantAttributeHandler;

/** An old fluid attribute handler, whose light level the host reads as {@code getLightEmission} since 26.1. */
public interface LegacyFluidAttributeHandler extends FluidVariantAttributeHandler {

    /** The old name; a handler that never overrode it keeps the host's default light level. */
    default int getLuminance(FluidVariant variant) {
        return FluidVariantAttributeHandler.super.getLightEmission(variant);
    }

    @Override
    default int getLightEmission(FluidVariant variant) {
        return getLuminance(variant);
    }
}
