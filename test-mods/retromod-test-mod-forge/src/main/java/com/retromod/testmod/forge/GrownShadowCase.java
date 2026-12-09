/*
 * Retromod Test Mod (Forge)
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.forge;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Snowball;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerStartedEvent;
import org.slf4j.LoggerFactory;

/** Mixins that shadow a method whose host shape grew still apply, and the old shadow answers as before (#443). */
final class GrownShadowCase {

    private GrownShadowCase() {}

    static void register() {
        MinecraftForge.EVENT_BUS.addListener(GrownShadowCase::check);
    }

    private static void check(ServerStartedEvent event) {
        LoggerFactory.getLogger("Retromod-Test-Forge").info(
                "[Retromod-Test-Forge] Shadows of isAboveGround() and float getGravity() apply where the host changed them: {}",
                result(event));
    }

    private static String result(ServerStartedEvent event) {
        // Forge 1.20.1 to 1.20.4 run SRG member names and these mixins have no refmap, so they cannot apply there.
        if (srgHost()) return "skipped: SRG host, the mixins have no refmap";
        if (!GrownShadowProbe.class.isAssignableFrom(Player.class)) return "fail: the Player mixin did not apply";
        Snowball snowball = new Snowball(EntityType.SNOWBALL, event.getServer().overworld());
        if (!(snowball instanceof GrownShadowProbe probe)) return "fail: the ThrowableProjectile mixin did not apply";
        double gravity = probe.retromod$oldShadowValue();
        return Math.abs(gravity - 0.03) < 1e-6 ? "success" : "fail: the old getGravity() answered " + gravity;
    }

    // An SRG host has no Mojang name for the step check.
    private static boolean srgHost() {
        for (java.lang.reflect.Method method : Player.class.getDeclaredMethods()) {
            if (method.getName().equals("isAboveGround")) return false;
        }
        return true;
    }
}
