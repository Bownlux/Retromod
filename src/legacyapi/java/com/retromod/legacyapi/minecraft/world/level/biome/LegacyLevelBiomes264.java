/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.level.biome;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;

/** The quart-based biome reads 26.4 replaced with block-based ones; it links only on 26.4 and newer. */
public final class LegacyLevelBiomes264 {

    private LegacyLevelBiomes264() {}

    /** {@code level.getBiomeManager()}: a manager that reads the level's biomes, since 26.4 levels keep none. */
    public static BiomeManager getBiomeManager(LevelReader level) {
        return new LegacyLevelBiomeManager264(level);
    }

    /** {@code level.getNoiseBiome(x, y, z)} at quart coordinates: the level's biome at the quart's first block. */
    public static Holder<Biome> getNoiseBiome(LevelReader level, int x, int y, int z) {
        return level.getBiome(QuartPos.toBlock(x), QuartPos.toBlock(y), QuartPos.toBlock(z));
    }

    /** {@code level.getUncachedNoiseBiome(x, y, z)}: the generator's biome there, which 26.4 reads at block coordinates. */
    public static Holder<Biome> getUncachedNoiseBiome(LevelReader level, int x, int y, int z) {
        return level.getUncachedBiome(QuartPos.toBlock(x), QuartPos.toBlock(y), QuartPos.toBlock(z));
    }

    /** {@code chunk.getNoiseBiome(x, y, z)} at quart coordinates. */
    public static Holder<Biome> getNoiseBiome(ChunkAccess chunk, int x, int y, int z) {
        return chunk.getBiome(QuartPos.toBlock(x), QuartPos.toBlock(y), QuartPos.toBlock(z));
    }

    /** {@code section.getNoiseBiome(x, y, z)} at section-relative quarts, 0 to 3, which 26.4 reads as blocks 0 to 15. */
    public static Holder<Biome> getNoiseBiome(LevelChunkSection section, int x, int y, int z) {
        return section.getBiome(QuartPos.toBlock(x), QuartPos.toBlock(y), QuartPos.toBlock(z));
    }

    /** {@code manager.getNoiseBiomeAtQuart(x, y, z)}, which 26.4 calls getNoiseBiome. */
    public static Holder<Biome> getNoiseBiomeAtQuart(BiomeManager manager, int x, int y, int z) {
        return manager.getNoiseBiome(x, y, z);
    }

    /** {@code manager.getNoiseBiomeAtPosition(x, y, z)}: the noise biome of the quart holding the block at that point. */
    public static Holder<Biome> getNoiseBiomeAtPosition(BiomeManager manager, double x, double y, double z) {
        return manager.getNoiseBiome(QuartPos.fromBlock((int) Math.floor(x)), QuartPos.fromBlock((int) Math.floor(y)),
                QuartPos.fromBlock((int) Math.floor(z)));
    }

    /** {@code manager.getNoiseBiomeAtPosition(pos)}: the noise biome of the quart holding the block. */
    public static Holder<Biome> getNoiseBiomeAtPosition(BiomeManager manager, BlockPos pos) {
        return manager.getNoiseBiome(QuartPos.fromBlock(pos.getX()), QuartPos.fromBlock(pos.getY()), QuartPos.fromBlock(pos.getZ()));
    }
}
