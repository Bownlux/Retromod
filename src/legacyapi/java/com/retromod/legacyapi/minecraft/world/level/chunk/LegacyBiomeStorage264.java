/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.level.chunk;

import com.mojang.serialization.Codec;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import net.minecraft.world.level.chunk.Strategy;

/** Old quart reads, writes and codecs of section biomes, on the per-block biome storage 26.4 gave the old names; it links only on 26.4. */
public final class LegacyBiomeStorage264 {

    // A 26.3 section kept one biome per 4x4x4 quart; 26.4 keeps one per block, so a quart is four blocks per side.
    private static final int QUART_SIDE = 4;

    private LegacyBiomeStorage264() {}

    /** {@code biomes.get(x, y, z)} at quart coordinates: the biome at the quart's first block. */
    public static Object get(PalettedContainer<?> biomes, int x, int y, int z) {
        return biomes.get(QuartPos.toBlock(x), QuartPos.toBlock(y), QuartPos.toBlock(z));
    }

    /** {@code biomes.get(x, y, z)} through the read-only view, at quart coordinates. */
    public static Object getReadOnly(PalettedContainerRO<?> biomes, int x, int y, int z) {
        return biomes.get(QuartPos.toBlock(x), QuartPos.toBlock(y), QuartPos.toBlock(z));
    }

    /** {@code biomes.set(x, y, z, biome)} at quart coordinates: every block of the quart, under the container's lock. */
    public static void set(PalettedContainer<Object> biomes, int x, int y, int z, Object biome) {
        biomes.acquire();
        try {
            fillQuart(biomes, x, y, z, biome);
        } finally {
            biomes.release();
        }
    }

    /** {@code biomes.getAndSet(x, y, z, biome)} at quart coordinates, under the container's lock. */
    public static Object getAndSet(PalettedContainer<Object> biomes, int x, int y, int z, Object biome) {
        biomes.acquire();
        try {
            Object old = get(biomes, x, y, z);
            fillQuart(biomes, x, y, z, biome);
            return old;
        } finally {
            biomes.release();
        }
    }

    /** {@code biomes.getAndSetUnchecked(x, y, z, biome)} at quart coordinates, without the lock as before. */
    public static Object getAndSetUnchecked(PalettedContainer<Object> biomes, int x, int y, int z, Object biome) {
        Object old = get(biomes, x, y, z);
        fillQuart(biomes, x, y, z, biome);
        return old;
    }

    private static void fillQuart(PalettedContainer<Object> biomes, int x, int y, int z, Object biome) {
        int bx = QuartPos.toBlock(x), by = QuartPos.toBlock(y), bz = QuartPos.toBlock(z);
        biomes.fillUnchecked(bx, by, bz, bx + QUART_SIDE - 1, by + QUART_SIDE - 1, bz + QUART_SIDE - 1, biome);
    }

    /** {@code factory.biomeContainerCodec()}: 26.4's per-block codec, which also reads a 26.3 quart container a mod saved. */
    public static Codec<PalettedContainerRO<Holder<Biome>>> biomeContainerCodec(PalettedContainerFactory factory) {
        Strategy<Holder<Biome>> blocks = factory.biomeStrategy();
        Holder<Biome> fallback = factory.defaultBiome();
        Codec<PalettedContainerRO<Holder<Biome>>> quarts = factory.noiseBiomeContainerCodec()
                .xmap(old -> spreadQuarts(old, blocks, fallback), container -> container);
        return Codec.withAlternative(factory.biomeContainerCodec(), quarts);
    }

    /** {@code PalettedContainer.codecRW(values, strategy, fallback)}; a per-block biome codec also reads old quart data. */
    public static <T> Codec<PalettedContainer<T>> codecRW(Codec<T> values, Strategy<T> strategy, T fallback) {
        Codec<PalettedContainer<T>> host = PalettedContainer.codecRW(values, strategy, fallback);
        if (!isBlockBiomes(strategy)) return host;
        Codec<PalettedContainer<T>> quarts = PalettedContainer.codecRW(values, Strategy.createForNoiseBiomes(strategy.globalMap()), fallback)
                .xmap(old -> spreadQuarts(old, strategy, fallback), container -> container);
        return Codec.withAlternative(host, quarts);
    }

    /** {@code PalettedContainer.codecRO(values, strategy, fallback)}; a per-block biome codec also reads old quart data. */
    public static <T> Codec<PalettedContainerRO<T>> codecRO(Codec<T> values, Strategy<T> strategy, T fallback) {
        Codec<PalettedContainerRO<T>> host = PalettedContainer.codecRO(values, strategy, fallback);
        if (!isBlockBiomes(strategy)) return host;
        Codec<PalettedContainerRO<T>> quarts = PalettedContainer.codecRO(values, Strategy.createForNoiseBiomes(strategy.globalMap()), fallback)
                .xmap(old -> spreadQuarts(old, strategy, fallback), container -> container);
        return Codec.withAlternative(host, quarts);
    }

    // The per-block biome strategy is its own class, the one createForBiomes returns for any id map.
    private static boolean isBlockBiomes(Strategy<?> strategy) {
        return strategy.getClass() == Strategy.createForBiomes(strategy.globalMap()).getClass();
    }

    // A quart container from old data becomes a per-block one in which each block takes its quart's biome.
    private static <T> PalettedContainer<T> spreadQuarts(PalettedContainerRO<T> quarts, Strategy<T> blocks, T fallback) {
        PalettedContainer<T> out = new PalettedContainer<>(fallback, blocks);
        for (int y = 0; y < QUART_SIDE; y++) {
            for (int z = 0; z < QUART_SIDE; z++) {
                for (int x = 0; x < QUART_SIDE; x++) {
                    int bx = QuartPos.toBlock(x), by = QuartPos.toBlock(y), bz = QuartPos.toBlock(z);
                    out.fillUnchecked(bx, by, bz, bx + QUART_SIDE - 1, by + QUART_SIDE - 1, bz + QUART_SIDE - 1, quarts.get(x, y, z));
                }
            }
        }
        return out;
    }
}
