/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.content.shared;

import com.retromod.loaderapi.fabric.v26.content.LegacyFuelTables;
import net.fabricmc.fabric.api.event.Event;

/** The old Fabric API {@code FuelValueEvents} that 26.3 removed, one type for every mod. */
public interface LegacyFuelValueEvents {

    /** The old {@code BUILD}; Retromod fires it each time the host builds item components. */
    Event<LegacyFuelBuildCallback> BUILD = LegacyFuelTables.buildEvent();

    /** The old {@code EXCLUSIONS}, fired right after {@code BUILD} with the same builder. */
    Event<LegacyFuelExclusionsCallback> EXCLUSIONS = LegacyFuelTables.exclusionsEvent();
}
