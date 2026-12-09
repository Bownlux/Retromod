/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.level;

import net.minecraft.server.level.ServerEntityGetter;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.phys.AABB;

import java.util.List;

/** Entity lookups 1.21.1 mods call on any level from their AI goals, which 1.21.2 moved to the server level. */
public final class LegacyEntityQueries {

    private LegacyEntityQueries() {}

    /**
     * Old {@code level.getNearestEntity(entities, conditions, source, x, y, z)}, answered by the server level.
     * Targeting conditions need a server level from 1.21.2, so a client level finds none, as no goal runs there.
     */
    public static LivingEntity getNearestEntity(Object level, List<? extends LivingEntity> entities,
            TargetingConditions conditions, LivingEntity source, double x, double y, double z) {
        return level instanceof ServerEntityGetter server ? server.getNearestEntity(entities, conditions, source, x, y, z) : null;
    }

    /** Old {@code level.getNearestEntity(type, conditions, source, x, y, z, area)}, answered the same way. */
    public static LivingEntity getNearestEntity(Object level, Class<? extends LivingEntity> type,
            TargetingConditions conditions, LivingEntity source, double x, double y, double z, AABB area) {
        return level instanceof ServerEntityGetter server ? server.getNearestEntity(type, conditions, source, x, y, z, area) : null;
    }
}
