/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.core.dispenser;

import net.minecraft.core.dispenser.DispenseBehavior;
import net.minecraft.core.dispenser.PlaceBlockDispenseBehavior;

/** 26.3's {@code ShulkerBoxDispenseBehavior}, which places the block item in front; it links only on 26.4 and newer. */
public class LegacyShulkerBoxDispenseBehavior extends LegacyHostDispenseBehavior {

    public LegacyShulkerBoxDispenseBehavior() {}

    @Override
    DispenseBehavior host() {
        return PlaceBlockDispenseBehavior.INSTANCE;
    }
}
