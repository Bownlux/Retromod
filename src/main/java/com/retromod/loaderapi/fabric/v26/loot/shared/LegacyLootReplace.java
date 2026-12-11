/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.loot.shared;

import com.retromod.loaderapi.fabric.v26.loot.LegacyLootEvents;

/** The old Fabric API v2 {@code LootTableEvents.Replace}, one type that every mod shares. */
public interface LegacyLootReplace {

    /** The 1.20.5 to 1.21.1 shape, {@code replaceLootTable(ResourceKey, LootTable, LootTableSource)}: a new table or null. */
    default Object replaceLegacyLootTable(Object key, Object table, Object source) {
        return LegacyLootEvents.replace(this, key, table, source);
    }

    /** The 1.19.3 to 1.20.4 shape, {@code replaceLootTable(ResourceManager, LootManager, Identifier, LootTable, LootTableSource)}. */
    default Object replaceLegacyLootTableById(Object resources, Object lootManager, Object id, Object table,
            Object source) {
        return LegacyLootEvents.replace(this, LegacyLootEvents.tableKey(id), table, source);
    }
}
