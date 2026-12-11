/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.fluids;

import com.retromod.shim.common.embedded.LegacyLog;
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.client.extensions.common.IClientFluidExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;

/** NeoForge 26.3's client fluid type extension calls, answered per fluid as NeoForge 26.4 registers them. */
public final class LegacyFluidClientExtensions {

    private LegacyFluidClientExtensions() {}

    /** {@code event.registerFluidType(extensions, types...)}: the extensions go to every fluid of each type. */
    public static void registerFluidType(RegisterClientExtensionsEvent event, IClientFluidExtensions extensions,
            LegacyFluidType... types) {
        for (LegacyFluidType type : types) {
            List<Fluid> fluids = type.fluids();
            if (fluids.isEmpty()) {
                LegacyLog.warn("Retromod could not give client fluid extensions to the old fluid type " + type
                        + ", because no fluid was built from it");
                continue;
            }
            event.registerFluid(extensions, fluids.toArray(new Fluid[0]));
        }
    }

    /** {@code event.registerFluidType(extensions, holders...)}. */
    public static void registerFluidType(RegisterClientExtensionsEvent event, IClientFluidExtensions extensions,
            Holder<?>... types) {
        for (Holder<?> holder : types) {
            if (holder.value() instanceof LegacyFluidType type) registerFluidType(event, extensions, type);
        }
    }

    /** {@code event.isFluidTypeRegistered(type)}: whether the type's first fluid has extensions. */
    public static boolean isFluidTypeRegistered(RegisterClientExtensionsEvent event, LegacyFluidType type) {
        List<Fluid> fluids = type.fluids();
        return !fluids.isEmpty() && event.isFluidRegistered(fluids.get(0));
    }

    /** {@code IClientFluidTypeExtensions.of(type)}: the extensions of the type's first fluid. */
    public static IClientFluidExtensions of(LegacyFluidType type) {
        return IClientFluidExtensions.of(LegacyFluidTypes.firstFluid(type));
    }
}
