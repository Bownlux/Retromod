/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.loot.shared;

import com.retromod.loaderapi.fabric.v26.loot.LegacyLootEvents;

/** The old Fabric API v2 {@code LootTableEvents.Modify}, one type that every mod shares. */
public interface LegacyLootModify {

    // A lambda overrides the erased method of its own shape; the other one reaches it through the helper.

    /** The 1.20.5 to 1.21.1 shape, {@code modifyLootTable(ResourceKey, LootTable.Builder, LootTableSource)}. */
    default void modifyLegacyLootTable(Object key, Object builder, Object source) {
        LegacyLootEvents.modify(this, key, builder, source);
    }

    /** The 1.19.3 to 1.20.4 shape, {@code modifyLootTable(ResourceManager, LootManager, Identifier, LootTable.Builder, LootTableSource)}. */
    default void modifyLegacyLootTableById(Object resources, Object lootManager, Object id, Object builder,
            Object source) {
        LegacyLootEvents.modify(this, LegacyLootEvents.tableKey(id), builder, source);
    }
}
