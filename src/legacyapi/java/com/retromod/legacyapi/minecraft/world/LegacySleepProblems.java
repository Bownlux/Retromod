/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world;

import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player.BedSleepingProblem;

/** The old enum of sleep problems over the record that replaced it, so an old switch over the problems still runs. */
public final class LegacySleepProblems {

    /** The two old constants the record dropped: a bed that cannot work here, and one that cannot be used now. */
    public static final BedSleepingProblem NOT_POSSIBLE_HERE = new BedSleepingProblem(null);
    public static final BedSleepingProblem NOT_POSSIBLE_NOW = new BedSleepingProblem(Component.translatable("block.minecraft.bed.no_sleep"));

    /** Where an unknown problem lands: the old OTHER_PROBLEM. */
    private static final int OTHER_PROBLEM = 4;

    private LegacySleepProblems() {}

    /** The old {@code values()}, in the old enum's order. */
    public static BedSleepingProblem[] values() {
        return new BedSleepingProblem[] {NOT_POSSIBLE_HERE, NOT_POSSIBLE_NOW, BedSleepingProblem.TOO_FAR_AWAY,
                BedSleepingProblem.OBSTRUCTED, BedSleepingProblem.OTHER_PROBLEM, BedSleepingProblem.NOT_SAFE};
    }

    /** The old {@code problem.ordinal()}: its place in {@link #values()}. */
    public static int ordinal(BedSleepingProblem problem) {
        BedSleepingProblem[] all = values();
        for (int i = 0; i < all.length; i++) {
            if (all[i] == problem) return i;
        }
        // A bed rule builds a new problem with its message, so an equal problem is the same one. The game's own come first.
        for (int i = all.length - 1; i >= 0; i--) {
            if (all[i].equals(problem)) return i;
        }
        return OTHER_PROBLEM;
    }
}
