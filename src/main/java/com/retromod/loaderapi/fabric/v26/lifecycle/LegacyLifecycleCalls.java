/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.lifecycle;

import com.retromod.loaderapi.fabric.v26.HostEvents;
import com.retromod.loaderapi.fabric.v26.HostLink;
import com.retromod.loaderapi.fabric.v26.HostLink.Member;

/** Calls an old mod makes on the events lifecycle v0 callbacks, where the host callback takes other arguments. */
public final class LegacyLifecycleCalls {

    static final String SERVER_LEVEL = "net/minecraft/server/level/ServerLevel";
    static final Member END_LEVEL_TICK = Member.virtual(
            "net/fabricmc/fabric/api/event/lifecycle/v1/ServerTickEvents$EndLevelTick", "onEndTick",
            "(L" + SERVER_LEVEL + ";)V");

    private LegacyLifecycleCalls() {}

    /** Old {@code WorldTickCallback.tick(Level)} on a callback; the host callback takes server levels only. */
    public static void worldTick(Object callback, Object level) {
        boolean serverLevel = HostLink.type(SERVER_LEVEL).map(type -> type.isInstance(level)).orElse(false);
        if (serverLevel) HostEvents.call(END_LEVEL_TICK, callback, level);
    }
}
