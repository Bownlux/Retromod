/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.level.block;

import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.sounds.BlockSoundSet;
import net.minecraft.world.level.block.state.BlockState;

/** A block's 26.3 {@code getSoundType} on 26.4, which asks a block for its sound set key instead; it links only on 26.4 and newer. */
public final class LegacySoundTypes264 {

    private LegacySoundTypes264() {}

    /** The sound type a 26.4 sound set key stands for; no key is silence. */
    public static LegacySoundType fromSounds(Optional<ResourceKey<BlockSoundSet>> sounds) {
        return sounds.map(LegacySoundType::forKey).orElse(LegacySoundType.EMPTY);
    }

    /** The key a block's old override answers 26.4 with: none for silence, else its set, else the block's own default. */
    public static Optional<ResourceKey<BlockSoundSet>> toSounds(LegacySoundType type, Optional<ResourceKey<BlockSoundSet>> inherited) {
        if (type == LegacySoundType.EMPTY) return Optional.empty();
        ResourceKey<BlockSoundSet> key = LegacySoundType.keyOf(type);
        return key != null ? Optional.of(key) : inherited;
    }

    /** NeoForge 26.3's level-aware {@code block.getSoundType(state, level, pos, entity)}, whatever block it was called on. */
    public static LegacySoundType ofIn(Object block, BlockState state, LevelReader level, BlockPos pos, Entity entity) {
        return LegacySoundType.of(state, level, pos, entity);
    }
}
