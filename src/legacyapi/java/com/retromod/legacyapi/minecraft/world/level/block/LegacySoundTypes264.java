/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.level.block;

import java.lang.reflect.Field;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.sounds.BlockSoundSet;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;

/** A block's 26.3 {@code getSoundType} on 26.4, which asks a block for its sound set key instead; it links only on 26.4 and newer. */
public final class LegacySoundTypes264 {

    private static volatile Field blockSoundSet;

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

    /** A read of the old {@code block.soundType} field: the type for the sound set the block keeps. */
    @SuppressWarnings("unchecked")
    public static LegacySoundType blockSoundType(BlockBehaviour block) {
        try {
            return fromSounds((Optional<ResourceKey<BlockSoundSet>>) soundSetField().get(block));
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw unreadable(block, e);
        }
    }

    /** A write of the old {@code block.soundType} field: the block plays the written type's sound set from then on. */
    @SuppressWarnings("unchecked")
    public static void setBlockSoundType(BlockBehaviour block, LegacySoundType type) {
        try {
            Field field = soundSetField();
            // A mod's own sounds that match no sound set have no 26.4 form, so the block keeps the set it had.
            field.set(block, toSounds(type, (Optional<ResourceKey<BlockSoundSet>>) field.get(block)));
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw unreadable(block, e);
        }
    }

    // 26.4 keeps a block's sound set key in a protected final field where 26.3 kept the sound type.
    private static Field soundSetField() throws NoSuchFieldException {
        Field field = blockSoundSet;
        if (field == null) {
            field = BlockBehaviour.class.getDeclaredField("blockSoundSet");
            field.setAccessible(true);
            blockSoundSet = field;
        }
        return field;
    }

    private static IllegalStateException unreadable(BlockBehaviour block, Exception cause) {
        return new IllegalStateException("A mod built for 26.3 used the sound type field of " + block + ", and Retromod could not "
                + "reach 26.4's sound set there. Report this with the mod and the log.", cause);
    }
}
