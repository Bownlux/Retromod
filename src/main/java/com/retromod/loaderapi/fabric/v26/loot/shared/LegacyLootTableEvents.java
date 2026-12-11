/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.loot.shared;

import com.retromod.loaderapi.fabric.v26.loot.LegacyLootEvents;
import net.fabricmc.fabric.api.event.Event;

/** The old Fabric API v2 {@code LootTableEvents}: three events that every mod shares, fired by the host's v3 events. */
public final class LegacyLootTableEvents {

    /** The old {@code REPLACE}. */
    public static final Event<LegacyLootReplace> REPLACE = LegacyLootEvents.replaceEvent();

    /** The old {@code MODIFY}. */
    public static final Event<LegacyLootModify> MODIFY = LegacyLootEvents.modifyEvent();

    /** The old {@code ALL_LOADED}. */
    public static final Event<LegacyLootLoaded> ALL_LOADED = LegacyLootEvents.loadedEvent();

    private LegacyLootTableEvents() {}
}
