/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world;

import com.mojang.datafixers.util.Either;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Unit;
import net.minecraft.world.attribute.BedRule;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractBedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.dimension.DimensionType;

/** Bed members that later versions replaced with bed rules, each answered through the rule that applies. */
public final class LegacyBedLinkGaps {

    private LegacyBedLinkGaps() {}

    /** 1.20.1's {@code dimensionType.bedWorks()}: whether the dimension's bed rule lets a bed set the spawn, which an exploding bed never does. */
    public static boolean bedWorks(DimensionType type) {
        BedRule rule = type.attributes().applyModifier(EnvironmentAttributes.BED_RULE, EnvironmentAttributes.BED_RULE.defaultValue());
        return rule.canSetSpawn() != BedRule.Rule.NEVER;
    }

    /** 26.1's {@code player.startSleepInBed(pos)}: 26.3 also takes the bed block, its state and the bed rule there. */
    public static Either<Player.BedSleepingProblem, Unit> startSleepInBed(Player player, BlockPos pos) {
        Level level = player.level();
        BlockState state = level.getBlockState(pos);
        // A mod's own bed is no vanilla bed, so the white bed stands in for the statistic and the rule it reads.
        AbstractBedBlock bed = state.getBlock() instanceof AbstractBedBlock own ? own : (AbstractBedBlock) Blocks.BED.white();
        return player.startSleepInBed(bed, state, bed.getBedRule(level, pos), pos);
    }

    /** The old {@code entity.startSleeping(pos)}, which returned nothing; 26.3 returns whether the entity lay down. */
    public static void startSleeping(LivingEntity entity, BlockPos pos) {
        entity.startSleeping(pos);
    }

    /** 1.21.11's {@code rule.explodes()}: 26.3 calls it destroying the bed on use. */
    public static boolean explodes(BedRule rule) {
        return rule.destroyOnUse();
    }
}
