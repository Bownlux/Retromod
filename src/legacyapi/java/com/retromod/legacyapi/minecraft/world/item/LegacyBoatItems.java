/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.item;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.BoatItem;
import net.minecraft.world.item.Item;

/** The boat item constructor that took its entity type, which 26.4 reads from the item's properties instead. */
public final class LegacyBoatItems {

    private LegacyBoatItems() {}

    /** {@code new BoatItem(type, properties)}: the properties name the boat entity the item places. */
    public static BoatItem create(EntityType<?> type, Item.Properties properties) {
        return new BoatItem(properties.spawns(type));
    }
}
