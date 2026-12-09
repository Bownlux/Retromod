/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.sounds;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

import java.util.Optional;

/** The {@code Holder.Reference} 26.3's {@code SoundEvents} fields held, from the plain {@code Holder} 26.4 declares. */
public final class LegacySoundHolders {

    private static volatile SoundEvent silence;

    private LegacySoundHolders() {}

    /** The sound's registry reference: the holder itself when it is one, else the registry's own. */
    public static Holder.Reference<SoundEvent> reference(Holder<SoundEvent> holder) {
        if (holder instanceof Holder.Reference<SoundEvent> reference) return reference;
        return BuiltInRegistries.SOUND_EVENT.get(holder.unwrapKey().orElseThrow()).orElseThrow();
    }

    /** 26.3's {@code SoundEvents.WOOD_BREAK} and its kin: one slot of the collection 26.4 keeps for each block material. */
    @SuppressWarnings("unchecked")
    public static SoundEvent blockSound(Object slot) {
        // A slot is an Optional holder, erased to Object on the host.
        Optional<Holder<SoundEvent>> sound = (Optional<Holder<SoundEvent>>) slot;
        return sound.isPresent() ? sound.get().value() : silence();
    }

    /** Stands in where 26.3 played {@code SoundEvents.EMPTY} and 26.4 leaves the sound out; old callers expect an event. */
    public static SoundEvent silence() {
        SoundEvent empty = silence;
        if (empty == null) silence = empty = SoundEvent.createVariableRangeEvent(Identifier.withDefaultNamespace("intentionally_empty"));
        return empty;
    }
}
