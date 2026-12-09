/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.entity.animal.cow;

import com.retromod.legacyapi.minecraft.sounds.LegacySoundHolders;
import net.minecraft.core.Holder;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.animal.cow.CowSoundVariant;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Optional;

/** 26.3's cow sound variant accessors on 26.4, where each sound became optional; it links only on 26.4 and newer. */
public final class LegacyCowSoundVariant {

    // 26.4's accessors return Optional, which the 26.3 shape these classes compile against cannot name.
    private static final MethodHandle AMBIENT = accessor("ambientSound");
    private static final MethodHandle HURT = accessor("hurtSound");
    private static final MethodHandle DEATH = accessor("deathSound");
    private static final MethodHandle STEP = accessor("stepSound");

    private LegacyCowSoundVariant() {}

    /** {@code variant.ambientSound()}. */
    public static Holder<SoundEvent> ambientSound(CowSoundVariant variant) {
        return sound(AMBIENT, variant);
    }

    /** {@code variant.hurtSound()}. */
    public static Holder<SoundEvent> hurtSound(CowSoundVariant variant) {
        return sound(HURT, variant);
    }

    /** {@code variant.deathSound()}. */
    public static Holder<SoundEvent> deathSound(CowSoundVariant variant) {
        return sound(DEATH, variant);
    }

    /** {@code variant.stepSound()}. */
    public static Holder<SoundEvent> stepSound(CowSoundVariant variant) {
        return sound(STEP, variant);
    }

    // 26.4 plays nothing for a sound the variant leaves out; an old caller expects a holder, so it gets silence.
    @SuppressWarnings("unchecked")
    private static Holder<SoundEvent> sound(MethodHandle accessor, CowSoundVariant variant) {
        Optional<Holder<SoundEvent>> sound;
        try {
            sound = (Optional<Holder<SoundEvent>>) accessor.invoke(variant);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("Could not read a cow sound from " + variant, e);
        }
        return sound.isPresent() ? sound.get() : Holder.direct(LegacySoundHolders.silence());
    }

    private static MethodHandle accessor(String name) {
        try {
            return MethodHandles.lookup().findVirtual(CowSoundVariant.class, name, MethodType.methodType(Optional.class));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("This Minecraft version has no CowSoundVariant." + name + "() returning Optional, "
                    + "so Retromod cannot give an old mod its cow sounds. Report this with the Retromod and Minecraft versions.", e);
        }
    }
}
