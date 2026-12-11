/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.entity;

import net.fabricmc.fabric.api.entity.event.v1.EntitySleepEvents;
import net.fabricmc.fabric.api.util.EventResult;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;

/** Old Fabric callbacks' InteractionResult as Fabric API 26.1's EventResult, and back for old calls. */
public final class LegacyEventResults {

    private LegacyEventResults() {}

    /** PASS leaves the decision to others, FAIL denies, and a result that consumes the action allows, as the old callbacks read. */
    public static EventResult fromInteraction(InteractionResult result) {
        if (result == null || result instanceof InteractionResult.Pass) return EventResult.PASS;
        if (result instanceof InteractionResult.Fail) return EventResult.DENY;
        return result.consumesAction() ? EventResult.ALLOW : EventResult.PASS;
    }

    /** The old answer for a host result: ALLOW succeeds, DENY fails, PASS passes. */
    public static InteractionResult toInteraction(EventResult result) {
        if (result == EventResult.ALLOW) return InteractionResult.SUCCESS;
        return result == EventResult.DENY ? InteractionResult.FAIL : InteractionResult.PASS;
    }

    /** An old call to {@code callback.allowBed(...)}, answered by the host's method. */
    public static InteractionResult allowBed(EntitySleepEvents.AllowBed callback, LivingEntity entity, BlockPos sleepingPos,
            BlockState state, boolean vanillaResult) {
        return toInteraction(callback.allowBed(entity, sleepingPos, state, vanillaResult));
    }

    /** An old call to {@code callback.allowNearbyMonsters(...)}, answered by the host's method. */
    public static InteractionResult allowNearbyMonsters(EntitySleepEvents.AllowNearbyMonsters callback, Player player,
            BlockPos sleepingPos, boolean vanillaResult) {
        return toInteraction(callback.allowNearbyMonsters(player, sleepingPos, vanillaResult));
    }

    /** An old call to {@code callback.allowSleepTime(...)}, answered by the host's method. */
    public static InteractionResult allowSleepTime(EntitySleepEvents.AllowSleepTime callback, Player player,
            BlockPos sleepingPos, boolean vanillaResult) {
        return toInteraction(callback.allowSleepTime(player, sleepingPos, vanillaResult));
    }
}
