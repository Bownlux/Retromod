/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import com.retromod.testmod.probe.MovedHookProbe;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.projectile.thrown.SnowballEntity;
import net.minecraft.server.MinecraftServer;

/** An old hook on a method 26.4 left to the superclass still runs for the old class, from a new mixin on the superclass. */
public final class Test214MovedOverrideHook implements Test {

    private final MinecraftServer server;

    public Test214MovedOverrideHook(MinecraftServer server) {
        this.server = server;
    }

    @Override
    public String description() {
        return "a hook on SnowballEntity.handleStatus runs on 26.4, where only ThrowableBallProjectile has the method";
    }

    @Override
    public TestResult run() {
        // LegacyMovedOverrideMixin counts each call; status 3 is the snowball's hit, which only spawns particles.
        SnowballEntity snowball = new SnowballEntity(EntityType.SNOWBALL, server.getOverworld());
        int before = MovedHookProbe.snowballStatus;
        snowball.handleStatus((byte) 3);
        if (MovedHookProbe.snowballStatus == before + 1) return TestResult.success();
        return TestResult.fail("the hook ran " + (MovedHookProbe.snowballStatus - before)
                + " time(s) for one call, so it did not follow the method to its new class");
    }
}
