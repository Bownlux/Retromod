/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.entity;

import net.minecraft.world.entity.ConversionParams;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;

/** {@code Mob.convertTo(type, keepEquipment)}, which 1.21.2 replaced with conversion parameters. */
public final class LegacyMobConversions {

    private LegacyMobConversions() {}

    /** The mob turned into {@code type} in place, or null when it is already removed or the type cannot be made. */
    public static <T extends Mob> T convertTo(Mob mob, EntityType<T> type, boolean keepEquipment) {
        // The old method kept loot pickup together with the equipment, and had no step after the swap.
        return mob.convertTo(type, ConversionParams.single(mob, keepEquipment, keepEquipment), converted -> {});
    }
}
