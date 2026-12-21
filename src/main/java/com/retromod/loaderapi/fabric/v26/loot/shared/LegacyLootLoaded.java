/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.loot.shared;

import com.retromod.loaderapi.fabric.v26.loot.LegacyLootEvents;

/** The old Fabric API v2 {@code LootTableEvents.Loaded}, one type that every mod shares. */
public interface LegacyLootLoaded {

    /** The 1.20.5 to 1.21.1 shape, {@code onLootTablesLoaded(ResourceManager, Registry)}. */
    default void onLegacyLootTablesLoaded(Object resources, Object registry) {
        LegacyLootEvents.loaded(this, resources, registry);
    }

    /** The 1.19.3 to 1.20.4 shape, {@code onLootTablesLoaded(ResourceManager, LootManager)}; 26.x has no loot manager to pass. */
    default void onLegacyLootTablesLoadedWithManager(Object resources, Object lootManager) {
        LegacyLootEvents.loaded(this, resources, null);
    }
}
