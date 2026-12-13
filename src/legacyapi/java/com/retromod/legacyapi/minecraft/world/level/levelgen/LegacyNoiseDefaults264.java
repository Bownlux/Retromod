/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.level.levelgen;

import java.util.List;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.material.rule.BlockRule;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import net.minecraft.world.level.levelgen.material.rule.SequenceRule;

/** 26.3's default block of noise settings, which 26.4 leaves to the material rule; it links only on 26.4 and newer. */
public final class LegacyNoiseDefaults264 {

    private LegacyNoiseDefaults264() {}

    /** {@code settings.defaultBlock()}: the block 26.4's material rule ends on, which is what fills solid noise. */
    public static BlockState defaultBlock(NoiseGeneratorSettings settings) {
        BlockState fallback = lastBlock(settings.materialRule().value(), 0);
        if (fallback != null) return fallback;
        // A rule that ends on a condition names no default, so the dimension's usual stone stands in, read from its fluid.
        BlockState fluid = settings.defaultFluid();
        if (fluid.is(Blocks.LAVA)) return Blocks.NETHERRACK.defaultBlockState();
        if (fluid.isAir()) return Blocks.END_STONE.defaultBlockState();
        return Blocks.STONE.defaultBlockState();
    }

    // The unconditional block a rule falls back to: a sequence's last rule, through rules stored as holders.
    private static BlockState lastBlock(MaterialRule rule, int depth) {
        if (rule == null || depth > 32) return null;
        if (rule instanceof BlockRule block) return block.resultState();
        if (rule instanceof MaterialRule.HolderHolder held) return lastBlock(held.holder().value(), depth + 1);
        if (rule instanceof SequenceRule sequence && !sequence.sequence().isEmpty()) {
            List<MaterialRule> rules = sequence.sequence();
            return lastBlock(rules.get(rules.size() - 1), depth + 1);
        }
        return null;
    }
}
