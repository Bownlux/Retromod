/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.forge.event;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelAccessor;
import net.minecraftforge.common.util.Result;
import net.minecraftforge.eventbus.api.bus.EventBus;
import net.minecraftforge.eventbus.api.event.MutableEvent;

/** Forge 26.3's sapling growth event on Forge 26.4, which removed it: old listeners and posters link, and it never fires. */
public final class LegacyBlockFeatureGrowEvent264 extends MutableEvent {

    /** The bus old listeners join; Forge 26.4 posts nothing to it. */
    public static final EventBus<LegacyBlockFeatureGrowEvent264> BUS = EventBus.create(LegacyBlockFeatureGrowEvent264.class);

    private final LevelAccessor level;
    private final RandomSource randomSource;
    private final BlockPos pos;
    private Holder<?> feature;
    private Result result = Result.DEFAULT;

    public LegacyBlockFeatureGrowEvent264(LevelAccessor level, RandomSource randomSource, BlockPos pos, Holder<?> feature) {
        this.level = level;
        this.randomSource = randomSource;
        this.pos = pos;
        this.feature = feature;
    }

    /** {@code ForgeEventFactory.blockGrowFeature(...)}: the event as no listener changed it, since Forge 26.4 has none to ask. */
    public static LegacyBlockFeatureGrowEvent264 blockGrowFeature(LevelAccessor level, RandomSource randomSource, BlockPos pos,
            Holder<?> feature) {
        return new LegacyBlockFeatureGrowEvent264(level, randomSource, pos, feature);
    }

    public LevelAccessor getLevel() {
        return level;
    }

    public RandomSource getRandomSource() {
        return randomSource;
    }

    public BlockPos getPos() {
        return pos;
    }

    public Holder<?> getFeature() {
        return feature;
    }

    public void setFeature(Holder<?> feature) {
        this.feature = feature;
    }

    /** {@code setFeature(key)}: the feature the level's registry holds under the key, or none. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void setFeature(ResourceKey<?> key) {
        this.feature = (Holder<?>) level.registryAccess().lookupOrThrow((ResourceKey) Registries.FEATURE).get((ResourceKey) key)
                .orElse(null);
    }

    public Result getResult() {
        return result;
    }

    public void setResult(Result result) {
        this.result = result;
    }
}
