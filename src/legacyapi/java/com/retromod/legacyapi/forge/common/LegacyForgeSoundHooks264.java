/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.forge.common;

import com.retromod.legacyapi.minecraft.world.level.block.LegacySoundType;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.sounds.BlockSoundSet;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.extensions.IForgeBlock;
import net.minecraftforge.common.extensions.IForgeBlockState;

/** Forge 26.3's level-aware {@code getSoundType} on Forge 26.4, whose block and state hooks answer 26.4 sound sets. */
public final class LegacyForgeSoundHooks264 {

    private LegacyForgeSoundHooks264() {}

    /** {@code block.getSoundType(state, level, pos, entity)}: the block's 26.4 hook, which reaches an old override through its bridge. */
    public static LegacySoundType ofIn(Object block, BlockState state, LevelReader level, BlockPos pos, Entity entity) {
        return fromHolder(((IForgeBlock) block).getSoundsAsHolder(state, level, pos, entity));
    }

    /** {@code state.getSoundType(level, pos, entity)}: the state's block answers, as Forge 26.3's state hook asked it. */
    public static LegacySoundType of(BlockState state, LevelReader level, BlockPos pos, Entity entity) {
        return fromHolder(((IForgeBlockState) (Object) state).getSoundsAsHolder(level, pos, entity));
    }

    /** The holder an old override answers with: none for silence, its set from the level, else the block's default. */
    public static Optional<Holder<BlockSoundSet>> toHolder(LegacySoundType type, Optional<Holder<BlockSoundSet>> inherited,
            LevelReader level) {
        if (type == LegacySoundType.EMPTY) return Optional.empty();
        Optional<Holder.Reference<BlockSoundSet>> found = lookup(type, level);
        return found.isPresent() ? Optional.of(found.get()) : inherited;
    }

    /** The set an old override answers with: the empty set for silence, its set from the level, else the block's default. */
    public static BlockSoundSet toSet(LegacySoundType type, BlockSoundSet inherited, LevelReader level) {
        // Forge 26.4's game reads this form, and 26.4 answers a block without sounds with the empty set.
        if (type == LegacySoundType.EMPTY) return BlockSoundSet.EMPTY;
        return lookup(type, level).map(Holder::value).orElse(inherited);
    }

    // The level's own registry, so a data pack's change to a vanilla set counts, as it does for 26.4's own blocks.
    private static Optional<Holder.Reference<BlockSoundSet>> lookup(LegacySoundType type, LevelReader level) {
        ResourceKey<BlockSoundSet> key = LegacySoundType.keyOf(type);
        if (key == null || level == null) return Optional.empty();
        return level.registryAccess().lookupOrThrow(Registries.BLOCK_SOUND_SET).get(key);
    }

    /** The old type for a Forge 26.4 sound holder answer, as an old override's super call reads it: none for silence. */
    public static LegacySoundType fromHolder(Optional<Holder<BlockSoundSet>> sounds) {
        if (sounds.isEmpty()) return LegacySoundType.EMPTY;
        return sounds.get().unwrapKey().map(LegacySoundType::forKey).orElse(LegacySoundType.EMPTY);
    }
}
