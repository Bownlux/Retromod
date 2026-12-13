/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.level.block;

import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.level.block.sounds.BlockSoundSet;

import java.util.Optional;

/** Turns 26.3's SoundType into 26.4's BlockSoundSet and back, for host methods that kept their name but take the set. */
public final class LegacySoundSetConversions {

    private LegacySoundSetConversions() {}

    /** The set an old sound type plays: its volume, pitch and five sounds. */
    public static BlockSoundSet toSet(LegacySoundType type) {
        if (type == null) return null;
        return new BlockSoundSet(type.getVolume(), type.getPitch(), Holder.direct(type.getBreakSound()),
                Holder.direct(type.getStepSound()), Holder.direct(type.getPlaceSound()), Holder.direct(type.getHitSound()),
                Holder.direct(type.getFallSound()));
    }

    /** The old sound type for a set the game passes: vanilla's own constant when the set is vanilla's, so {@code ==} still matches. */
    public static LegacySoundType toType(BlockSoundSet set) {
        if (set == null) return LegacySoundType.EMPTY;
        LegacySoundType type = new LegacySoundType(set.volume(), set.pitch(), event(set.breakSound()), event(set.stepSound()),
                event(set.placeSound()), event(set.hitSound()), event(set.fallSound()));
        // The constructor names the vanilla set with the same five sounds; it is the same set only with the same volume and pitch.
        ResourceKey<BlockSoundSet> key = LegacySoundType.keyOf(type);
        if (key == null) return type;
        LegacySoundType vanilla = LegacySoundType.forKey(key);
        return vanilla.getVolume() == type.getVolume() && vanilla.getPitch() == type.getPitch() ? vanilla : type;
    }

    private static SoundEvent event(Optional<Holder<SoundEvent>> holder) {
        return holder.map(Holder::value).orElse(null);
    }
}
