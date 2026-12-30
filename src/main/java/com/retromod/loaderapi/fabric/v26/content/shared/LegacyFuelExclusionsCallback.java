/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.content.shared;

/** The old Fabric API {@code FuelValueEvents.ExclusionsCallback}, one type for every mod. */
@FunctionalInterface
public interface LegacyFuelExclusionsCallback {

    /** Old {@code buildExclusions(FuelValues.Builder, Context)}. */
    void buildExclusions(LegacyFuelValuesBuilder builder, LegacyFuelValueContext context);
}
