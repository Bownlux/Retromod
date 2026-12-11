/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.core.dispenser;

import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DispenseBehavior;
import net.minecraft.world.item.ItemStack;

/** An old optional behavior that does its work through one of 26.4's dispense behaviors; it links only on 26.4 and newer. */
abstract class LegacyHostDispenseBehavior extends LegacyOptionalDispenseItemBehavior {

    /** The 26.4 behavior that does the work. */
    abstract DispenseBehavior host();

    @Override
    protected ItemStack execute(BlockSource source, ItemStack stack) {
        DispenseBehavior.DispenseResult result = host().execute(source, stack);
        boolean worked = result instanceof DispenseBehavior.DispenseResult.Success;
        setSuccess(worked);
        return worked ? ((DispenseBehavior.DispenseResult.Success) result).remaining() : stack;
    }
}
