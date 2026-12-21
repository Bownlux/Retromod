/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import java.lang.reflect.Method;
import java.util.Arrays;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.passive.HorseEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.sound.BlockSoundGroup;
import net.minecraft.world.World;

/** Naturalist's zebra overrides a horse's gallop sound and calls super; 26.4 passes the sound as a sound set instead. */
public final class Test179OldGallopSoundOverride implements Test {

    private final MinecraftServer server;

    public Test179OldGallopSoundOverride(MinecraftServer server) {
        this.server = server;
    }

    @Override
    public String description() {
        return "a horse's own gallop sound override runs and its super call reaches the game, and from 26.4 it answers the sound set form";
    }

    @Override
    public TestResult run() {
        try {
            Zebra zebra = new Zebra(server.getOverworld());
            zebra.gallop(BlockSoundGroup.STONE);
            if (!zebra.heard) return TestResult.fail("the override did not run");
            // The game calls the sound set form from 26.4, so the old override needs it to be heard at all.
            if (!Test178OldServerLootManager.hostBefore("26.4") && Arrays.stream(Zebra.class.getDeclaredMethods())
                    .noneMatch(Test179OldGallopSoundOverride::takesSoundSet)) {
                return TestResult.fail("the zebra has no gallop sound form that takes 26.4's sound set");
            }
            return TestResult.success();
        } catch (LinkageError e) {
            return TestResult.fail(e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    // The name is the one the game uses on hosts with Mojang names, where this check runs.
    private static boolean takesSoundSet(Method method) {
        return method.getName().equals("playGallopSound") && method.getParameterCount() == 1
                && method.getParameterTypes()[0].getSimpleName().equals("BlockSoundSet");
    }

    static final class Zebra extends HorseEntity {
        boolean heard;

        Zebra(World world) {
            super(EntityType.HORSE, world);
        }

        @Override
        protected void playWalkSound(BlockSoundGroup group) {
            heard = true;
            super.playWalkSound(group);
        }

        void gallop(BlockSoundGroup group) {
            playWalkSound(group);
        }
    }
}
