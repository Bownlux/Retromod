/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.fabricmc.fabric.api.mininglevel.v1.MiningLevelManager;
import net.minecraft.block.Blocks;
import net.minecraft.registry.tag.BlockTags;

/** The mining level API v1, which Farmer's Delight's bundled Porting Lib calls, read from the host's block tags. */
public final class Test151OldMiningLevels implements Test {

    @Override
    public String description() {
        return "MiningLevelManager reads the levels of vanilla blocks from the host's tool tags";
    }

    @Override
    public TestResult run() {
        int diamondOre = MiningLevelManager.getRequiredMiningLevel(Blocks.DIAMOND_ORE.getDefaultState());
        if (diamondOre != 2) return TestResult.fail("diamond ore needs level " + diamondOre + ", not 2");
        int dirt = MiningLevelManager.getRequiredMiningLevel(Blocks.DIRT.getDefaultState());
        if (dirt != -1) return TestResult.fail("dirt needs level " + dirt + ", not -1");
        if (!BlockTags.NEEDS_IRON_TOOL.equals(MiningLevelManager.getBlockTag(2))) {
            return TestResult.fail("level 2 maps to " + MiningLevelManager.getBlockTag(2));
        }
        return TestResult.success();
    }
}
