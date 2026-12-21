/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.level;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.DebugLevelSource;
import net.minecraft.world.level.levelgen.structure.StructureStart;

/** Level, entity and structure start reads 26.4 removed, answered from what it keeps; it links only on 26.4 and newer. */
public final class LegacyLevelCalls264 {

    private LegacyLevelCalls264() {}

    /** {@code level.isDebug()}: a server level is the debug world when its generator is; a client level no longer knows. */
    public static boolean isDebug(Level level) {
        return level instanceof ServerLevel server && server.getChunkSource().getGenerator() instanceof DebugLevelSource;
    }

    /** {@code player.isHurt()}: alive and below full health, as 26.3 answered. */
    public static boolean isHurt(Player player) {
        float health = player.getHealth();
        return health > 0.0F && health < player.getMaxHealth();
    }

    /** A read of {@code entity.wasTouchingWater}, the flag 26.3's isInWater returned. */
    public static boolean wasTouchingWater(Entity entity) {
        return entity.isInWater();
    }

    /** A write of {@code entity.wasTouchingWater}: 26.4 works the flag out from the fluids around the entity, so nothing changes. */
    public static void setWasTouchingWater(Entity entity, boolean value) {
    }

    /** {@code start.isValid()}: 26.4 answers a missing structure with null, where 26.3 gave an empty start. */
    public static boolean isValid(StructureStart start) {
        return start != null && !start.getPieces().isEmpty();
    }

    /** A read of {@code StructureStart.INVALID_START}: 26.4's missing structure is null, so old comparisons and returns match it. */
    public static StructureStart invalidStart() {
        return null;
    }
}
