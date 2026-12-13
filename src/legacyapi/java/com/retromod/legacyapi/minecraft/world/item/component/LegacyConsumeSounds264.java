/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.item.component;

import net.minecraft.core.Holder;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

/** Answers old consume sound override checks and calls, for vanilla's entities, which no longer implement it, and a mod's own. */
public final class LegacyConsumeSounds264 {

    // Whether a class answers 26.4's override itself, as the wandering trader and a bridged mod entity do. Found once per class.
    private static final ClassValue<Boolean> OVERRIDES = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            try {
                return type.getMethod("getConsumeSoundOverride", ItemStack.class).getDeclaringClass() != LivingEntity.class;
            } catch (NoSuchMethodException | SecurityException e) {
                return false;
            }
        }
    };

    private LegacyConsumeSounds264() {}

    /** {@code instanceof OverrideConsumeSound}: a mod's own implementation, or a living entity that overrides 26.4's consume sound. */
    public static boolean isOverride(Object value) {
        if (value instanceof LegacyOverrideConsumeSound) return true;
        return value instanceof LivingEntity && OVERRIDES.get(value.getClass());
    }

    /** {@code override.getConsumeSound(stack)}: the mod's own answer, else the entity's 26.4 override, or null when it has none. */
    public static SoundEvent getConsumeSound(Object value, ItemStack stack) {
        if (value instanceof LegacyOverrideConsumeSound own) return own.getConsumeSound(stack);
        // Another mod's copy of the interface is reached through the override its entity was given.
        if (!(value instanceof LivingEntity living)) return null;
        return living.getConsumeSoundOverride(stack).map(Holder::value).orElse(null);
    }
}
