/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.item.component;

import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.item.ItemStack;

/** The consume sound override entities implemented before 26.4 moved it to {@code LivingEntity.getConsumeSoundOverride}. */
public interface LegacyOverrideConsumeSound {

    /** The sound this entity makes while it eats or drinks {@code stack}. */
    SoundEvent getConsumeSound(ItemStack stack);
}
