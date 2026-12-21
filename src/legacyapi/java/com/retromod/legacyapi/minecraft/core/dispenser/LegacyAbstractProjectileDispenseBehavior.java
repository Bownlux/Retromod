/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.core.dispenser;

import net.minecraft.core.Direction;
import net.minecraft.core.Position;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DispenserBlock;

/** 1.20.1's {@code AbstractProjectileDispenseBehavior}: the subclass builds the projectile, this fires it; it links only on 26.4 and newer. */
public abstract class LegacyAbstractProjectileDispenseBehavior extends LegacyDefaultDispenseItemBehavior {

    public LegacyAbstractProjectileDispenseBehavior() {}

    @Override
    public ItemStack execute(BlockSource source, ItemStack stack) {
        Level level = source.level();
        Position position = DispenserBlock.getDispensePosition(source);
        Direction facing = source.state().getValue(DispenserBlock.FACING);
        Projectile projectile = getProjectile(level, position, stack);
        // Aimed out of the dispenser face and a little upward, with the subclass's speed and spread.
        projectile.shoot(facing.getStepX(), facing.getStepY() + 0.1F, facing.getStepZ(), getPower(), getUncertainty());
        level.addFreshEntity(projectile);
        stack.shrink(1);
        return stack;
    }

    @Override
    protected void playSound(BlockSource source) {
        source.level().levelEvent(LegacyProjectileDispenseBehavior.LAUNCH_SOUND, source.pos(), 0);
    }

    protected abstract Projectile getProjectile(Level level, Position position, ItemStack stack);

    protected float getUncertainty() {
        return 6.0F;
    }

    protected float getPower() {
        return 1.1F;
    }
}
