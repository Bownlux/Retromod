/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.server.level;

import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/** {@code ServerLevel.sendParticles} to one player with a single distance flag, which 1.21.4 split in two. */
public final class LegacyServerParticles {

    private LegacyServerParticles() {}

    /** The old flag is the new limiter override, and particles are not forced to show, as before the split. */
    public static boolean sendParticles(ServerLevel level, ServerPlayer player, ParticleOptions particle, boolean longDistance,
            double x, double y, double z, int count, double xOffset, double yOffset, double zOffset, double speed) {
        return level.sendParticles(player, particle, longDistance, false, x, y, z, count, xOffset, yOffset, zOffset, speed);
    }
}
