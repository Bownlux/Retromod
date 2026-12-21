/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.sounds;

import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.valueproviders.ConstantFloat;

/** 26.3's empty sound constants and getOrResolve on 26.4, where a sound that cannot play fails to resolve instead. */
public final class LegacyEmptySounds {

    public static final Identifier EMPTY_SOUND_LOCATION = Identifier.withDefaultNamespace("empty");
    public static final Sound EMPTY_SOUND = sound(EMPTY_SOUND_LOCATION);
    public static final Identifier INTENTIONALLY_EMPTY_SOUND_LOCATION = Identifier.withDefaultNamespace("intentionally_empty");
    public static final WeighedSoundEvents INTENTIONALLY_EMPTY_SOUND_EVENT = new WeighedSoundEvents((Component) null);
    public static final Sound INTENTIONALLY_EMPTY_SOUND = sound(INTENTIONALLY_EMPTY_SOUND_LOCATION);

    private LegacyEmptySounds() {}

    /** Whether an old sound's {@code getOrResolve} chose a sound, as 26.3's engine checked before it played one. */
    public static boolean selected(SoundInstance instance, WeighedSoundEvents events) {
        // 26.3 skipped an unknown event and both empty sounds; 26.4 skips whatever fails to resolve.
        if (events == null || events == INTENTIONALLY_EMPTY_SOUND_EVENT) return false;
        Sound sound = instance.getSound();
        return sound != null && sound != EMPTY_SOUND && sound != INTENTIONALLY_EMPTY_SOUND;
    }

    /** {@code instance.getOrResolve(manager)}: 26.4 resolves and picks the sound in one step and answers whether it did. */
    public static WeighedSoundEvents getOrResolve(SoundInstance instance, SoundManager manager) {
        return resolved(instance.resolveAndSelectSound(manager), instance);
    }

    /** The event 26.3's getOrResolve returned after a resolution: the one chosen, or null when nothing resolved. */
    public static WeighedSoundEvents resolved(boolean resolved, SoundInstance instance) {
        return resolved ? instance.getSoundEvent() : null;
    }

    /** A {@code super.getOrResolve} call, which Retromod turns back into a super call to the 26.4 form wherever it can. */
    public static WeighedSoundEvents superGetOrResolve(SoundInstance instance, SoundManager manager) {
        return getOrResolve(instance, manager);
    }

    // The values 26.3 built both empty sounds with.
    private static Sound sound(Identifier location) {
        return new Sound(location, ConstantFloat.of(1.0F), ConstantFloat.of(1.0F), 1, Sound.Type.FILE, false, false, 16);
    }
}
