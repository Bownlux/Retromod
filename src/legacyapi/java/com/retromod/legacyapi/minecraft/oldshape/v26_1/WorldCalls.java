/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.oldshape.v26_1;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.Vec3i;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.util.valueproviders.UniformInt;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.clock.ServerClockManager;
import net.minecraft.world.clock.WorldClock;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.entity.ai.village.poi.PoiTypeIds;
import net.minecraft.world.level.BlockAndLightGetter;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.UntintedParticleLeavesBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.blockpredicates.BlockPredicate;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;
import net.minecraft.world.level.levelgen.feature.stateproviders.RuleBasedStateProvider;
import net.minecraft.world.level.levelgen.feature.stateproviders.SimpleStateProvider;
import net.minecraft.world.level.levelgen.feature.treedecorators.PlaceOnGroundDecorator;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.lighting.LightEngine;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;

/** 26.1 world, block, spawn and world generation calls on 26.4, mostly renamed or moved members. */
public final class WorldCalls {

    private WorldCalls() {}

    /** {@code BlockPos.getCenter()}. */
    public static Vec3 getCenter(BlockPos pos) {
        return Vec3.atCenterOf(pos);
    }

    /** {@code BlockPos.getBottomCenter()}. */
    public static Vec3 getBottomCenter(BlockPos pos) {
        return Vec3.atBottomCenterOf(pos);
    }

    /** {@code Mth.smoothstep(double)}: 26.4 keeps only the float form, so the answer has float precision. */
    public static double smoothstep(double t) {
        return Mth.smoothstep((float) t);
    }

    /** {@code InteractionResult.SwingSource.CLIENT}, renamed. */
    public static InteractionResult.SwingSource swingSourceClient() {
        return InteractionResult.SwingSource.PREDICTED;
    }

    /** {@code PoiTypes.MEETING}: the keys moved to {@code PoiTypeIds}. */
    public static ResourceKey<PoiType> poiMeeting() {
        return PoiTypeIds.MEETING;
    }

    /** {@code LevelRenderer.getLightCoords(BlockAndLightGetter, BlockPos)}: the same helper moved to {@code LightCoordsUtil}. */
    public static int getLightCoords(BlockAndLightGetter level, BlockPos pos) {
        return LightCoordsUtil.getLightCoords(level, pos);
    }

    /** {@code ServerClockManager.getTotalTicks(Holder)}. */
    public static long getTotalTicks(ServerClockManager clocks, Holder<WorldClock> clock) {
        return clocks.getInstance(clock).totalTicks();
    }

    /** {@code new MobSpawnSettings.SpawnerData(EntityType, int, int)}: the old group size was a uniform range. */
    public static MobSpawnSettings.SpawnerData newSpawnerData(EntityType<?> type, int min, int max) {
        return new MobSpawnSettings.SpawnerData(type, UniformInt.of(min, max));
    }

    /** {@code SpawnerData.minCount()}. */
    public static int minCount(MobSpawnSettings.SpawnerData data) {
        return data.count().minInclusive();
    }

    /** {@code SpawnerData.maxCount()}. */
    public static int maxCount(MobSpawnSettings.SpawnerData data) {
        return data.count().maxInclusive();
    }

    /** {@code MobSpawnSettings.Builder.addSpawn(MobCategory, int, SpawnerData)}: the type and size now go in apart. */
    public static MobSpawnSettings.Builder addSpawn(MobSpawnSettings.Builder builder, MobCategory category, int weight,
            MobSpawnSettings.SpawnerData data) {
        return builder.addSpawn(data.type(), category, weight, data.count());
    }

    /** {@code Biome.getMobSettings()}: the biome's {@code NATURAL_MOB_SPAWNS} attribute. */
    public static MobSpawnSettings getMobSettings(Biome biome) {
        // Every vanilla biome sets it with an overlay, so applied to an empty base it gives the biome's own settings.
        return biome.getAttributes().applyModifier(EnvironmentAttributes.NATURAL_MOB_SPAWNS, MobSpawnSettings.EMPTY);
    }

    /** {@code new UntintedParticleLeavesBlock(float, ParticleOptions, Properties)}: no ambient leaves sounds, as in 26.1. */
    public static UntintedParticleLeavesBlock newUntintedParticleLeavesBlock(float chance, ParticleOptions particle,
            BlockBehaviour.Properties properties) {
        return new UntintedParticleLeavesBlock(chance, particle, java.util.Optional.empty(), properties);
    }

    /** {@code BlockState.emissiveRendering(BlockGetter, BlockPos)}: 26.4 decides it from the state alone. */
    public static boolean emissiveRendering(BlockState state, BlockGetter level, BlockPos pos) {
        return state.emissiveRendering();
    }

    /** {@code LightEngine.getLightBlockInto(...)}, renamed. */
    public static int getLightBlockInto(BlockState from, BlockState to, Direction direction, int dampening) {
        return LightEngine.getLightDampeningInto(from, to, direction, dampening);
    }

    /** {@code FluidState.canBeReplacedWith(BlockGetter, BlockPos, Fluid, Direction)}: 26.4 compares with the fluid's state. */
    public static boolean canBeReplacedWith(FluidState state, BlockGetter level, BlockPos pos, Fluid fluid, Direction direction) {
        return state.canBeReplacedWith(level, pos, fluid.defaultFluidState(), direction);
    }

    /** {@code ChunkGenerator.createStructures(...)}: 26.4 returns a future the old callers had no use for. */
    public static void createStructures(ChunkGenerator generator, RegistryAccess registries, ChunkGeneratorStructureState state,
            StructureManager structures, ChunkAccess chunk, StructureTemplateManager templates, ResourceKey<Level> dimension) {
        generator.createStructures(registries, state, structures, chunk, templates, dimension);
    }

    /** {@code BlockPredicate.matchesBlocks(List)}: the block at the origin. */
    public static BlockPredicate matchesBlocks(List<Block> blocks) {
        return BlockPredicate.matchesBlocks(Vec3i.ZERO, blocks);
    }

    /** {@code new RuleBasedStateProvider(BlockStateProvider, List)}: the fallback provider is now held directly. */
    public static RuleBasedStateProvider newRuleBasedStateProvider(BlockStateProvider fallback, List<RuleBasedStateProvider.Rule> rules) {
        return new RuleBasedStateProvider(Holder.direct(fallback), rules);
    }

    /** {@code SimpleStateProvider.simple(Block)}, moved. */
    public static SimpleStateProvider simple(Block block) {
        return BlockStateProvider.of(block);
    }

    /** {@code new PlaceOnGroundDecorator(int, int, int, BlockStateProvider)}: the provider is now held directly. */
    public static PlaceOnGroundDecorator newPlaceOnGroundDecorator(int tries, int xzSpread, int ySpread, BlockStateProvider provider) {
        return new PlaceOnGroundDecorator(tries, xzSpread, ySpread, Holder.direct(provider));
    }

    /** {@code StructureProcessor.processBlock(...)} with two block infos: 26.4 takes the original block's position instead. */
    public static StructureTemplate.StructureBlockInfo processBlock(StructureProcessor processor, LevelReader level, BlockPos offset,
            BlockPos pivot, StructureTemplate.StructureBlockInfo original, StructureTemplate.StructureBlockInfo current,
            StructurePlaceSettings settings) {
        return processor.processBlock(level, offset, pivot, original.pos(), current, settings);
    }
}
