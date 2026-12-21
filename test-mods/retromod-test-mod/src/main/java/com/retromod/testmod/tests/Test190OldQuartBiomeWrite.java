/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.WorldChunk;

/** A biome write at quart coordinates through a section's container, as WorldEdit and Carpet make it; 26.4 keeps one biome per block. */
public final class Test190OldQuartBiomeWrite implements Test {

    private final MinecraftServer server;

    public Test190OldQuartBiomeWrite(MinecraftServer server) {
        this.server = server;
    }

    @Override
    public String description() {
        return "a quart write through ChunkSection.getBiomeContainer() reaches the block in the middle of that quart";
    }

    @Override
    @SuppressWarnings("unchecked")
    public TestResult run() {
        try {
            ServerWorld world = server.getOverworld();
            RegistryEntry<Biome> desert = server.getRegistryManager().getOptional(RegistryKeys.BIOME)
                    .flatMap(biomes -> biomes.getEntry(BiomeKeys.DESERT)).orElse(null);
            if (desert == null) return TestResult.fail("no desert biome in the registry");
            // The top section of the spawn chunk is open sky, so the write and its undo touch nothing anyone sees.
            WorldChunk chunk = world.getChunk(0, 0);
            ChunkSection[] sections = chunk.getSectionArray();
            int index = sections.length - 1;
            int bottomY = chunk.sectionIndexToCoord(index) << 4;
            PalettedContainer<RegistryEntry<Biome>> biomes = (PalettedContainer<RegistryEntry<Biome>>) sections[index].getBiomeContainer();
            RegistryEntry<Biome> old = biomes.swapUnsafe(1, 1, 1, desert);
            try {
                // Quart (1, 1, 1) covers blocks 4 to 7; block 6 is in it on every host, and only a whole-quart write reaches it on 26.4.
                RegistryEntry<Biome> middle = world.getBiome(new BlockPos(6, bottomY + 6, 6));
                return middle.matchesKey(BiomeKeys.DESERT) ? TestResult.success()
                        : TestResult.fail("the middle of the written quart reads " + middle);
            } finally {
                biomes.swapUnsafe(1, 1, 1, old);
            }
        } catch (LinkageError e) {
            return TestResult.fail(e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }
}
