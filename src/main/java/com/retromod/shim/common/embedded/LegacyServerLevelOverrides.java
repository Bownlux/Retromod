/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common.embedded;

/** Notes when an old mob override that 1.21.2 stopped calling failed to link, so the game's own method ran instead. */
public final class LegacyServerLevelOverrides {

    private LegacyServerLevelOverrides() {}

    /** Logs the failure once for each mob class and method. */
    public static void fellBack(Object entity, String method, Throwable failure) {
        String type = entity.getClass().getName();
        LegacyLog.warnOnce("server-level-override:" + type + "#" + method, "The old " + method + " override in " + type
                + " uses something this Minecraft version does not have (" + failure + "), so the game's own " + method
                + " runs in its place.");
    }
}
