/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.core.dispenser;

import java.util.function.BiFunction;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.world.item.ItemStack;

/** A behavior registered through any mod's copy, seen through this copy's interface. */
record LegacyFunctionBehavior(BiFunction<BlockSource, ItemStack, ItemStack> function) implements LegacyDispenseItemBehavior {

    @Override
    public ItemStack dispense(BlockSource source, ItemStack stack) {
        return function.apply(source, stack);
    }
}
