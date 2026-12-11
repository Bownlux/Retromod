/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.core.dispenser;

import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.world.item.ItemStack;

/** 26.3's {@code DispenseItemBehavior}, which 26.4 replaced with data-driven dispense behaviors; it links only on 26.4 and newer. */
@FunctionalInterface
public interface LegacyDispenseItemBehavior {

    /** The behavior that does nothing; a dispenser holding its item stays still and silent, as on 26.3. */
    LegacyDispenseItemBehavior NOOP = LegacyDispensers.noopBehavior();

    /** Dispenses from {@code stack} and returns what stays in the slot. */
    ItemStack dispense(BlockSource source, ItemStack stack);
}
