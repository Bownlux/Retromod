/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.loot.shared;

/** The 1.16 to 1.20 Fabric API {@code LootTableLoadingCallback.LootTableSetter}, one type that every mod shares. */
public interface LegacyLootTableSetter {

    /** {@code set(LootTable)}: replaces the whole table being loaded. */
    void setLegacyLootTable(Object table);
}
