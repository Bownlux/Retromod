/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.core.dispenser;

import net.minecraft.core.Direction;
import net.minecraft.core.Position;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DispenseBehavior;
import net.minecraft.core.dispenser.DropItemDispenseBehavior;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DispenserBlock;

/** 26.3's {@code DefaultDispenseItemBehavior}: drops one item, then plays the click and the smoke; it links only on 26.4 and newer. */
public class LegacyDefaultDispenseItemBehavior implements LegacyDispenseItemBehavior {

    // The level events 26.3 played: the dispense click and the smoke puff in front of the block.
    static final int DISPENSE_SOUND = 1000;

    public LegacyDefaultDispenseItemBehavior() {}

    @Override
    public final ItemStack dispense(BlockSource source, ItemStack stack) {
        ItemStack left = execute(source, stack);
        playSound(source);
        playAnimation(source, source.state().getValue(DispenserBlock.FACING));
        return left;
    }

    /** Drops one item out of the front of the dispenser. */
    protected ItemStack execute(BlockSource source, ItemStack stack) {
        DropItemDispenseBehavior.spawnItem(source, stack.split(1));
        return stack;
    }

    /** {@code DefaultDispenseItemBehavior.spawnItem}: throws one stack out at {@code position}, spread by {@code accuracy}. */
    public static void spawnItem(Level level, ItemStack stack, int accuracy, Direction direction, Position position) {
        DropItemDispenseBehavior.spawnItem(level, stack, accuracy, direction, position);
    }

    protected void playSound(BlockSource source) {
        source.level().levelEvent(DISPENSE_SOUND, source.pos(), 0);
    }

    protected void playAnimation(BlockSource source, Direction direction) {
        DispenseBehavior.playDefaultAnimation(source, direction);
    }

    /** Uses one item and keeps {@code remainder}: in the slot when the stack runs out, otherwise in the dispenser or dropped. */
    protected ItemStack consumeWithRemainder(BlockSource source, ItemStack stack, ItemStack remainder) {
        DispenseBehavior.DispenseResult result = DispenseBehavior.consumeWithRemainder(source, stack, remainder);
        return result instanceof DispenseBehavior.DispenseResult.Success success ? success.remaining() : stack;
    }
}
