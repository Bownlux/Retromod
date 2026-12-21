/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.event;

import net.fabricmc.fabric.api.entity.event.v1.ServerEntityCombatEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ConversionParams;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;

/** Old calls to Fabric event callbacks whose 26.x method takes another argument, and what the host passes to old ones. */
public final class LegacyEventCalls {

    private LegacyEventCalls() {}

    /** An old {@code callback.afterKilledOtherEntity(level, entity, killed)}: the host adds the damage source. */
    public static void afterKilledOtherEntity(ServerEntityCombatEvents.AfterKilledOtherEntity callback, ServerLevel level,
            Entity entity, LivingEntity killed) {
        callback.afterKilledOtherEntity(level, entity, killed, killed.damageSources().generic());
    }

    /** An old {@code callback.onConversion(previous, converted, keepEquipment)}, with the old mob's team, as vanilla passes. */
    public static void onConversion(ServerLivingEntityEvents.MobConversion callback, Mob previous, Mob converted,
            boolean keepEquipment) {
        callback.onConversion(previous, converted, ConversionParams.single(previous, keepEquipment, false));
    }

    /** What an old conversion callback receives as its keep equipment flag. */
    public static boolean keepEquipment(ConversionParams params) {
        return params != null && params.keepEquipment();
    }
}
