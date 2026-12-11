/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.level.block.sounds;

import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.tags.TagKey;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FallingParticlesLeavesBlock;
import net.minecraft.world.level.block.UntintedParticleLeavesBlock;
import net.minecraft.world.level.block.sounds.AmbientLeavesBlockSoundPlayer;
import net.minecraft.world.level.block.state.BlockBehaviour;

/** 26.3's silent leaves sound player on 26.4, where leaves take an optional player and a player always has a sound; it links only on 26.4 and newer. */
public final class LegacyLeavesSounds264 {

    private LegacyLeavesSounds264() {}

    /** {@code AmbientLeavesBlockSoundPlayer.noAmbientSound()}: no player, which the leaves constructors read as an empty one. */
    public static AmbientLeavesBlockSoundPlayer noAmbientSound() {
        return null;
    }

    /** 26.3's constructor, whose sound was optional: a player with the sound, or none without one. */
    public static AmbientLeavesBlockSoundPlayer create(Optional<Holder<SoundEvent>> sound, int chance,
            Optional<TagKey<Block>> neighbours, int range, int needed) {
        return sound.map(holder -> new AmbientLeavesBlockSoundPlayer(holder, chance, neighbours, range, needed)).orElse(null);
    }

    /** 26.3's leaves constructor, for a constructor reference such as {@code UntintedParticleLeavesBlock::new}. */
    public static UntintedParticleLeavesBlock untinted(float chance, ParticleOptions particle, AmbientLeavesBlockSoundPlayer player,
            BlockBehaviour.Properties properties) {
        return new UntintedParticleLeavesBlock(chance, particle, Optional.ofNullable(player), properties);
    }

    public static FallingParticlesLeavesBlock falling(float chance, AmbientLeavesBlockSoundPlayer player, BlockBehaviour.Properties properties) {
        return new FallingParticlesLeavesBlock(chance, Optional.ofNullable(player), properties);
    }

    /** {@code player.ambientSound()} as 26.3 returned it, empty for the silent player. */
    public static Optional<Holder<SoundEvent>> ambientSound(AmbientLeavesBlockSoundPlayer player) {
        return player == null ? Optional.empty() : Optional.of(player.ambientSound());
    }
}
