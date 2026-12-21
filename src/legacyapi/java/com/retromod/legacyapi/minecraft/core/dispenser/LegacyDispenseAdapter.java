/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.core.dispenser;

import com.mojang.serialization.MapCodec;
import java.util.function.BiFunction;
import net.minecraft.core.Direction;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DispenseBehavior;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** The 26.4 dispense behavior an item gets once an old mod registers a behavior for it; it runs the item's newest old behavior. */
final class LegacyDispenseAdapter implements DispenseBehavior {

    private final Item item;

    LegacyDispenseAdapter(Item item) {
        this.item = item;
    }

    @Override
    public DispenseResult execute(BlockSource source, ItemStack stack) {
        BiFunction<BlockSource, ItemStack, ItemStack> behavior = LegacyDispensers.registered(item);
        if (behavior == null) return DispenseResult.failure();
        // 26.3's dispenser skipped the no-op behavior entirely: no item, no sound.
        if (behavior == LegacyDispensers.NOOP) return DispenseResult.stoppingFailure();
        return DispenseResult.success(behavior.apply(source, stack));
    }

    // An old behavior plays its own sound and smoke, as 26.3's dispenser left to it.
    @Override
    public void playSuccessSound(BlockSource source) {}

    @Override
    public void playFailureSound(BlockSource source) {}

    @Override
    public void playAnimation(BlockSource source, Direction direction) {}

    /** Never written: an item's default components are not saved or sent, and only defaults hold this. */
    @Override
    public MapCodec<? extends DispenseBehavior> codec() {
        return MapCodec.unit(this);
    }
}
