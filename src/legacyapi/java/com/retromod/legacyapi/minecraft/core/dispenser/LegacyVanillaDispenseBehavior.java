/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.core.dispenser;

import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DispenseBehavior;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** What 26.4 itself does for an item, as an old behavior a mod can keep and fall back to after it registers its own. */
final class LegacyVanillaDispenseBehavior implements LegacyDispenseItemBehavior {

    private final Item item;

    LegacyVanillaDispenseBehavior(Item item) {
        this.item = item;
    }

    @Override
    public ItemStack dispense(BlockSource source, ItemStack stack) {
        return DispenseBehavior.dispense(LegacyDispensers.vanillaBehaviors(stack, source.level().registryAccess()), source, stack);
    }

    Item item() {
        return item;
    }
}
