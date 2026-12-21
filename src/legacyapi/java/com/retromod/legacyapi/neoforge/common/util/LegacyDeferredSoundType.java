/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.common.util;

import com.retromod.legacyapi.minecraft.world.level.block.LegacySoundType;
import java.util.function.Supplier;
import net.minecraft.sounds.SoundEvent;

/** NeoForge 26.3's DeferredSoundType (Forge's ForgeSoundType) on 26.4: a sound type whose sounds are registered later. */
public class LegacyDeferredSoundType extends LegacySoundType {

    private final Supplier<SoundEvent> breakSound;
    private final Supplier<SoundEvent> stepSound;
    private final Supplier<SoundEvent> placeSound;
    private final Supplier<SoundEvent> hitSound;
    private final Supplier<SoundEvent> fallSound;

    // The sounds are read when asked for, since the mod builds the type before its sound events are registered.
    public LegacyDeferredSoundType(float volume, float pitch, Supplier<SoundEvent> breakSound, Supplier<SoundEvent> stepSound,
            Supplier<SoundEvent> placeSound, Supplier<SoundEvent> hitSound, Supplier<SoundEvent> fallSound) {
        super(volume, pitch, null, null, null, null, null);
        this.breakSound = breakSound;
        this.stepSound = stepSound;
        this.placeSound = placeSound;
        this.hitSound = hitSound;
        this.fallSound = fallSound;
    }

    @Override
    public SoundEvent getBreakSound() { return breakSound.get(); }

    @Override
    public SoundEvent getStepSound() { return stepSound.get(); }

    @Override
    public SoundEvent getPlaceSound() { return placeSound.get(); }

    @Override
    public SoundEvent getHitSound() { return hitSound.get(); }

    @Override
    public SoundEvent getFallSound() { return fallSound.get(); }
}
