/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.level.biome;

import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;

/** A level's old biome manager on 26.4, which keeps no manager per level: it answers with the level's own biome reads. */
public final class LegacyLevelBiomeManager264 extends BiomeManager {

    private final LevelReader level;

    public LegacyLevelBiomeManager264(LevelReader level) {
        // Both reads are answered below, so the noise source and zoom seed are never used.
        super(null, 0L);
        this.level = level;
    }

    /** The biome at a block, which 26.4 stores per block, so no zoom is needed. */
    @Override
    public Holder<Biome> getBiome(int x, int y, int z) {
        return level.getBiome(x, y, z);
    }

    /** The biome at quart coordinates, read at the quart's first block. */
    @Override
    public Holder<Biome> getNoiseBiome(int x, int y, int z) {
        return level.getBiome(QuartPos.toBlock(x), QuartPos.toBlock(y), QuartPos.toBlock(z));
    }
}
