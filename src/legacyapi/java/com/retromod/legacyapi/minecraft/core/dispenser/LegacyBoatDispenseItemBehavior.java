/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.core.dispenser;

import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DispenseBehavior;
import net.minecraft.core.dispenser.PlaceBoatDispenseBehavior;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;

/** 26.3's {@code BoatDispenseItemBehavior}, which places the boat in front or drops it; it links only on 26.4 and newer. */
public class LegacyBoatDispenseItemBehavior extends LegacyDefaultDispenseItemBehavior {

    // 26.3 handed a boat it could not place to a plain default behavior, which drops it with its own click and smoke.
    private final LegacyDefaultDispenseItemBehavior dropBehavior = new LegacyDefaultDispenseItemBehavior();

    /** 26.4 reads the boat from the dispensed item, so the type 26.3 took is not needed. */
    public LegacyBoatDispenseItemBehavior(EntityType<?> type) {}

    @Override
    public ItemStack execute(BlockSource source, ItemStack stack) {
        DispenseBehavior.DispenseResult result = PlaceBoatDispenseBehavior.INSTANCE.execute(source, stack);
        if (result instanceof DispenseBehavior.DispenseResult.Success success) return success.remaining();
        return dropBehavior.dispense(source, stack);
    }
}
