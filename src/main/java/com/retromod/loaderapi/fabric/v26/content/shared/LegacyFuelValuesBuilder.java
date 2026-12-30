/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.content.shared;

import java.util.function.Supplier;

/** The old vanilla {@code FuelValues.Builder} the fuel events hand out, one type for every mod. */
public interface LegacyFuelValuesBuilder extends Supplier<Object> {
    // Its calls go to LegacyFuelTables; get() answers the builder's table of items to burn times, which old mods read
    // as the builder's values field.
}
