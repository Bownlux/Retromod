/*
 * Retromod Test Mod (NeoForge)
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.neoforge;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Snowball;

/** Mixins that shadow the 1.20.4 shapes of two methods the host grew still apply, and the old shadows answer (#443). */
final class GrownShadowCase {

    private GrownShadowCase() {}

    static String run(ServerLevel level) {
        // The mixin plugin applies these mixins only where Retromod translates this test mod, from 1.21.2.
        if (!GrownShadowProbe.class.isAssignableFrom(Player.class)) return "skipped: this host runs the test mod untranslated";
        Snowball snowball = new Snowball(EntityType.SNOWBALL, level);
        if (!(snowball instanceof GrownShadowProbe probe)) return "fail: the ThrowableProjectile mixin did not apply";
        double gravity = probe.retromod$oldShadowValue();
        // A snowball keeps the thrown projectile gravity of 0.03.
        return Math.abs(gravity - 0.03) < 1e-6 ? "success" : "fail: the old getGravity() answered " + gravity;
    }
}
