/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.entity;

import com.google.common.collect.ImmutableSet;
import java.util.Optional;
import java.util.Set;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootTable;

/** The 26.1 and 26.2 {@code EntityType} constructors on 26.3 and newer, where block immunity is a tag and delta tracking a flag. */
public final class LegacyEntityTypeConstructors {

    private LegacyEntityTypeConstructors() {}

    /** {@code new EntityType(...)} with the blocks the type is immune to, as 26.1's builder passed them. */
    public static <T extends Entity> EntityType<T> entityType(EntityType.EntityFactory<T> factory, MobCategory category,
            boolean serialize, boolean summon, boolean fireImmune, boolean canSpawnFarFromPlayer, ImmutableSet<Block> immuneTo,
            EntityDimensions dimensions, float spawnDimensionsScale, int clientTrackingRange, int updateInterval,
            String descriptionId, Optional<ResourceKey<LootTable>> lootTable, FeatureFlagSet requiredFeatures,
            boolean allowedInPeaceful) {
        Set<Block> blocks = immuneTo == null ? Set.of() : immuneTo;
        // Every 26.1 type tracked its movement deltas; the host's builder still does unless told otherwise.
        if (blocks.isEmpty()) {
            return new EntityType<>(factory, category, serialize, summon, fireImmune, canSpawnFarFromPlayer,
                    BlockTags.DEFAULT_IMMUNE_TO, dimensions, spawnDimensionsScale, clientTrackingRange, updateInterval,
                    descriptionId, lootTable, requiredFeatures, allowedInPeaceful, true);
        }
        // A block tag cannot be made from code, so a type with its own blocks checks them itself.
        return new ImmuneToBlocks<>(factory, category, serialize, summon, fireImmune, canSpawnFarFromPlayer, blocks,
                dimensions, spawnDimensionsScale, clientTrackingRange, updateInterval, descriptionId, lootTable,
                requiredFeatures, allowedInPeaceful);
    }

    /** {@code new EntityType(...)} as 26.2 called it, with the immunity tag and no delta tracking flag. */
    public static <T extends Entity> EntityType<T> entityType(EntityType.EntityFactory<T> factory, MobCategory category,
            boolean serialize, boolean summon, boolean fireImmune, boolean canSpawnFarFromPlayer, TagKey<Block> immuneTo,
            EntityDimensions dimensions, float spawnDimensionsScale, int clientTrackingRange, int updateInterval,
            String descriptionId, Optional<ResourceKey<LootTable>> lootTable, FeatureFlagSet requiredFeatures,
            boolean allowedInPeaceful) {
        // A modded 26.2 type always tracked its movement deltas; the host's builder still does unless told otherwise.
        return new EntityType<>(factory, category, serialize, summon, fireImmune, canSpawnFarFromPlayer, immuneTo, dimensions,
                spawnDimensionsScale, clientTrackingRange, updateInterval, descriptionId, lootTable, requiredFeatures,
                allowedInPeaceful, true);
    }

    /** A type that is never hurt by its blocks, then by the default immunity tag's, as 26.1 checked its own set first. */
    static final class ImmuneToBlocks<T extends Entity> extends EntityType<T> {
        private final Set<Block> blocks;

        ImmuneToBlocks(EntityType.EntityFactory<T> factory, MobCategory category, boolean serialize, boolean summon,
                boolean fireImmune, boolean canSpawnFarFromPlayer, Set<Block> blocks, EntityDimensions dimensions,
                float spawnDimensionsScale, int clientTrackingRange, int updateInterval, String descriptionId,
                Optional<ResourceKey<LootTable>> lootTable, FeatureFlagSet requiredFeatures, boolean allowedInPeaceful) {
            super(factory, category, serialize, summon, fireImmune, canSpawnFarFromPlayer, BlockTags.DEFAULT_IMMUNE_TO,
                    dimensions, spawnDimensionsScale, clientTrackingRange, updateInterval, descriptionId, lootTable,
                    requiredFeatures, allowedInPeaceful, true);
            this.blocks = Set.copyOf(blocks);
        }

        @Override
        public boolean isBlockDangerous(BlockState state) {
            return !blocks.contains(state.getBlock()) && super.isBlockDangerous(state);
        }
    }
}
