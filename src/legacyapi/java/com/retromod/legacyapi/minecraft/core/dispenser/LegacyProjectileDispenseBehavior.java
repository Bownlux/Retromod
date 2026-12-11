/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.core.dispenser;

import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DispenseBehavior;
import net.minecraft.core.dispenser.ShootProjectileDispenseBehavior;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** 26.3's {@code ProjectileDispenseBehavior(item)}, which fires a projectile item; it links only on 26.4 and newer. */
public class LegacyProjectileDispenseBehavior extends LegacyDefaultDispenseItemBehavior {

    // The launch sound 26.3 played instead of the click.
    static final int LAUNCH_SOUND = 1002;

    public LegacyProjectileDispenseBehavior(Item item) {}

    /** Fires the item the way 26.4 fires a plain projectile item, or keeps the stack when the item is not one. */
    @Override
    public ItemStack execute(BlockSource source, ItemStack stack) {
        DispenseBehavior.DispenseResult result = ShootProjectileDispenseBehavior.DEFAULT.execute(source, stack);
        return result instanceof DispenseBehavior.DispenseResult.Success success ? success.remaining() : stack;
    }

    @Override
    protected void playSound(BlockSource source) {
        source.level().levelEvent(LAUNCH_SOUND, source.pos(), 0);
    }
}
