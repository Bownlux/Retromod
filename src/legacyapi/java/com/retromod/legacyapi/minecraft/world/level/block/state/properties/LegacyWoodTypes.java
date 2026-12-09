/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.level.block.state.properties;

import com.retromod.legacyapi.minecraft.world.level.block.LegacySoundType;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.level.block.sounds.BlockSoundSet;
import net.minecraft.world.level.block.state.properties.BlockSetType;
import net.minecraft.world.level.block.state.properties.WoodType;

/** 26.3's WoodType sound members on 26.4, where a wood names its block sounds by sound set key; it links only on 26.4 and newer. */
public final class LegacyWoodTypes {

    private LegacyWoodTypes() {}

    /** {@code new WoodType(name, setType, soundType, hangingSignSoundType, fenceGateClose, fenceGateOpen)}. */
    public static WoodType create(String name, BlockSetType setType, LegacySoundType soundType,
            LegacySoundType hangingSignSoundType, SoundEvent fenceGateClose, SoundEvent fenceGateOpen) {
        return new WoodType(name, setType, keyOr(soundType, LegacySoundType.WOOD),
                keyOr(hangingSignSoundType, LegacySoundType.HANGING_SIGN), fenceGateClose, fenceGateOpen);
    }

    /** {@code woodType.soundType()}. */
    public static LegacySoundType soundType(WoodType type) {
        return typeOf(type.blockSoundSet());
    }

    /** {@code woodType.hangingSignSoundType()}. */
    public static LegacySoundType hangingSignSoundType(WoodType type) {
        return typeOf(type.hangingSignSoundSet());
    }

    // A wood must name a sound set, so a type without one (silence, or a mod's own sounds) gets the set a plain 26.4 wood has.
    private static ResourceKey<BlockSoundSet> keyOr(LegacySoundType type, LegacySoundType plainWood) {
        ResourceKey<BlockSoundSet> key = type == null ? null : LegacySoundType.keyOf(type);
        return key != null ? key : LegacySoundType.keyOf(plainWood);
    }

    private static LegacySoundType typeOf(ResourceKey<BlockSoundSet> key) {
        return key == null ? LegacySoundType.EMPTY : LegacySoundType.forKey(key);
    }
}
