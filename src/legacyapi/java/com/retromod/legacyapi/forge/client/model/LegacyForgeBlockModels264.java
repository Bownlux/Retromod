/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.forge.client.model;

import java.util.List;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.data.ModelData;

/** Forge 26.3's model-data block model calls on Forge 26.4, which reads model data from the level instead. */
public final class LegacyForgeBlockModels264 {

    private LegacyForgeBlockModels264() {}

    /** {@code model.collectParts(random, parts, data)}: the model's parts as Forge 26.4 draws them without the level. */
    public static void collectParts(Object model, RandomSource random, List<BlockStateModelPart> parts, ModelData data) {
        ((BlockStateModel) model).collectParts(random, parts);
    }

    /** {@code model.particleMaterial(data)}: the model's own particle texture. */
    public static Material.Baked particleMaterial(Object model, ModelData data) {
        return ((BlockStateModel) model).particleMaterial();
    }

    /** {@code model.getModelData(level, pos, state, data)}: the data as given; Forge 26.4 models no longer change it here. */
    public static ModelData getModelData(Object model, BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData data) {
        return data;
    }
}
