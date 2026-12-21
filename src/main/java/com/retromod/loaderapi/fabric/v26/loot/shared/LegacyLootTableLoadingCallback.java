/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.loot.shared;

import com.retromod.loaderapi.fabric.v26.loot.LegacyLootEvents;
import net.fabricmc.fabric.api.event.Event;

/** The 1.16 to 1.20 Fabric API {@code LootTableLoadingCallback}, one type that every mod shares. */
public interface LegacyLootTableLoadingCallback {

    /** The old event; the host's v3 {@code MODIFY} fires it with the table's own builder. */
    Event<LegacyLootTableLoadingCallback> EVENT = LegacyLootEvents.loadingEvent();

    /** {@code onLootTableLoading(ResourceManager, LootManager, Identifier, FabricLootSupplierBuilder, LootTableSetter)}. */
    default void onLegacyLootTableLoading(Object resources, Object lootManager, Object id, Object builder,
            Object setter) {
        LegacyLootEvents.loading(this, resources, lootManager, id, builder, setter);
    }
}
