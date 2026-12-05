/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import com.retromod.testmod.probe.GrownShadowProbe;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.thrown.SnowballEntity;
import net.minecraft.server.MinecraftServer;

/** Mixins that shadow a method whose host shape grew still apply, and the old shadow answers as before (#443). */
public final class Test97GrownShadows implements Test {

    private final MinecraftServer server;

    public Test97GrownShadows(MinecraftServer server) {
        this.server = server;
    }

    @Override
    public String description() {
        return "shadows of isAboveGround() and float getGravity() still apply on hosts that changed them";
    }

    @Override
    public TestResult run() {
        // Loading the class applies the mixin; a shadow that cannot be found stops the whole mixin.
        if (!GrownShadowProbe.class.isAssignableFrom(PlayerEntity.class)) {
            return TestResult.fail("the PlayerEntity mixin did not apply");
        }
        SnowballEntity snowball = new SnowballEntity(EntityType.SNOWBALL, server.getOverworld());
        if (!(snowball instanceof GrownShadowProbe probe)) return TestResult.fail("the ThrownEntity mixin did not apply");
        double gravity = probe.retromod$oldShadowValue();
        // A snowball keeps the thrown projectile gravity of 0.03 on 1.20.1, 1.21.1 and 26.3.
        return Math.abs(gravity - 0.03) < 1e-6 ? TestResult.success() : TestResult.fail("the old getGravity() answered " + gravity);
    }
}
