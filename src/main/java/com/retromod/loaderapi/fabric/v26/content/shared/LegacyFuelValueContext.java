/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.content.shared;

/** The old Fabric API {@code FuelValueEvents.Context}, one type for every mod. */
public interface LegacyFuelValueContext {

    /** Old {@code baseSmeltTime()}: the smelt time the burn times are given for. */
    int baseSmeltTime();
}
