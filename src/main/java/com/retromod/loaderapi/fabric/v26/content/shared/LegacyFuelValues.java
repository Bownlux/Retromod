/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.content.shared;

import java.util.function.Supplier;

/** The old vanilla {@code FuelValues} table that 26.3 replaced with the {@code cooking_fuel} item component, one type for every mod. */
public interface LegacyFuelValues extends Supplier<Object> {
    // Its calls go to Retromod's helpers; get() answers the level or furnace it is bound to, or null.
}
