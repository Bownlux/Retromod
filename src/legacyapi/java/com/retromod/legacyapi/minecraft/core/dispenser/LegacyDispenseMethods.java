/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.core.dispenser;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.DropperBlock;

/** The old {@code DispenserBlock.getDispenseMethod} calls on 26.4, which dispenses from behaviors set per item. */
public final class LegacyDispenseMethods {

    private LegacyDispenseMethods() {}

    /** 26.3's {@code getDispenseMethod(level, stack)}: the item's old behavior, or one that runs 26.4's own; a dropper drops. */
    public static LegacyDispenseItemBehavior getDispenseMethod(DispenserBlock block, Level level, ItemStack stack) {
        return getDispenseMethod(block, stack);
    }

    /** The 1.20 {@code getDispenseMethod(stack)}, the same way. */
    public static LegacyDispenseItemBehavior getDispenseMethod(DispenserBlock block, ItemStack stack) {
        if (block instanceof DropperBlock) return new LegacyDefaultDispenseItemBehavior();
        return LegacyDispensers.behavior(stack.getItem());
    }
}
