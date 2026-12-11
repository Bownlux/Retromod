/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.sounds;

import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.sounds.SoundEvent;

/** 26.3's always-present sounds of items and animal variants, from the optional ones 26.4 keeps; it links only on 26.4 and newer. */
public final class LegacyOptionalSounds264 {

    private LegacyOptionalSounds264() {}

    /** The sound, or the silent event 26.3 used where 26.4 leaves the sound out, so an old caller never gets null. */
    public static Holder<SoundEvent> orSilence(Optional<Holder<SoundEvent>> sound) {
        return sound.isPresent() ? sound.get() : Holder.direct(LegacySoundHolders.silence());
    }
}
