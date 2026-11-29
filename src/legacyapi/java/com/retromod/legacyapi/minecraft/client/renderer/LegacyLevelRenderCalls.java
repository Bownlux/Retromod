/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.level.BlockAndLightGetter;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;

/** LevelRenderer and Minecraft calls that 26.2 moved to the game renderer, the level extractor, and LightCoordsUtil. */
public final class LegacyLevelRenderCalls {

    private LegacyLevelRenderCalls() {}

    /** {@code Minecraft.getMainRenderTarget()}: the game renderer's main target. */
    public static RenderTarget mainRenderTarget(Minecraft minecraft) {
        return minecraft.gameRenderer.mainRenderTarget();
    }

    /** {@code LevelRenderer.allChanged()}: the level extractor rebuilds every chunk section, as the old call did. */
    public static void allChanged(LevelRenderer levelRenderer) {
        Minecraft.getInstance().levelExtractor.allChanged();
    }

    /** {@code LevelRenderer.setSectionDirty(x, y, z)}: the level extractor recompiles that chunk section. */
    public static void setSectionDirty(LevelRenderer levelRenderer, int x, int y, int z) {
        Minecraft.getInstance().levelExtractor.setSectionDirty(x, y, z);
    }

    /**
     * {@code LevelRenderer.setSectionDirty(x, y, z, playerChanged)}, which mods opened with an access widener: the section
     * recompiles, though not on the main thread, since the host keeps that form private.
     */
    public static void setSectionDirty(LevelRenderer levelRenderer, int x, int y, int z, boolean playerChanged) {
        Minecraft.getInstance().levelExtractor.setSectionDirty(x, y, z);
    }

    /** {@code LevelRenderer.setSectionDirtyWithNeighbors(x, y, z)}: the section and its neighbors recompile. */
    public static void setSectionDirtyWithNeighbors(LevelRenderer levelRenderer, int x, int y, int z) {
        Minecraft.getInstance().levelExtractor.setSectionDirtyWithNeighbors(x, y, z);
    }

    /** {@code LevelRenderer.setSectionRangeDirty(...)}: every section in the range recompiles. */
    public static void setSectionRangeDirty(LevelRenderer levelRenderer, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        Minecraft.getInstance().levelExtractor.setSectionRangeDirty(minX, minY, minZ, maxX, maxY, maxZ);
    }

    /** {@code LevelRenderer.setBlocksDirty(...)}: every section the block range touches recompiles. */
    public static void setBlocksDirty(LevelRenderer levelRenderer, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        Minecraft.getInstance().levelExtractor.setBlocksDirty(minX, minY, minZ, maxX, maxY, maxZ);
    }

    /** {@code LevelRenderer.setBlockDirty(pos, old, new)}: the block's section recompiles when its look changed. */
    public static void setBlockDirty(LevelRenderer levelRenderer, BlockPos pos, BlockState oldState, BlockState newState) {
        Minecraft.getInstance().levelExtractor.setBlockDirty(pos, oldState, newState);
    }

    /** {@code LevelRenderer.blockChanged(level, pos, old, new, flags)}: the host's form takes only the position and flags. */
    public static void blockChanged(LevelRenderer levelRenderer, BlockGetter level, BlockPos pos, BlockState oldState,
            BlockState newState, int flags) {
        Minecraft.getInstance().levelExtractor.blockChanged(pos, flags);
    }

    /** {@code LevelRenderer.needsUpdate()}: the section graph and the clouds are rebuilt on the next frame. */
    public static void needsUpdate(LevelRenderer levelRenderer) {
        levelRenderer.sectionOcclusionGraph().invalidate();
        levelRenderer.cloudRenderer().markForRebuild();
    }

    /** {@code LevelRenderer.getLightColor(level, state, pos)}: the packed light with the default brightness. */
    public static int lightColor(BlockAndLightGetter level, BlockState state, BlockPos pos) {
        return LightCoordsUtil.getLightCoords(LightCoordsUtil.BrightnessGetter.DEFAULT, level, state, pos);
    }
}
