/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.content.shared;

/** The old Fabric API {@code FuelValueEvents.BuildCallback}, one type for every mod. */
@FunctionalInterface
public interface LegacyFuelBuildCallback {

    /** Old {@code build(FuelValues.Builder, Context)}. */
    void build(LegacyFuelValuesBuilder builder, LegacyFuelValueContext context);
}
