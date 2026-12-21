/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.core.dispenser;

import net.minecraft.core.dispenser.DispenseBehavior;
import net.minecraft.core.dispenser.ShearDispenseBehavior;

/** 26.3's {@code ShearsDispenseItemBehavior}, which shears what is in front; it links only on 26.4 and newer. */
public class LegacyShearsDispenseItemBehavior extends LegacyHostDispenseBehavior {

    public LegacyShearsDispenseItemBehavior() {}

    @Override
    DispenseBehavior host() {
        return ShearDispenseBehavior.INSTANCE;
    }
}
