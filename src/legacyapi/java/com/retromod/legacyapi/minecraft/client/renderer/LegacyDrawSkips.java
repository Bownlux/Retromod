/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer;

import com.retromod.shim.common.embedded.LegacyLog;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Remembers old drawing methods that stopped on a game member this version lacks, so they are skipped and logged once. */
public final class LegacyDrawSkips {

    private static final Set<String> SKIPPED = ConcurrentHashMap.newKeySet();

    private LegacyDrawSkips() {}

    /** Whether the method failed before, so its drawing is left out from then on. */
    public static boolean skips(String method) {
        return SKIPPED.contains(method);
    }

    /** Records the failure and logs it the first time. */
    public static void skipped(LinkageError error, String method) {
        if (!SKIPPED.add(method)) return;
        LegacyLog.warn("An old mod's drawing in " + method + " needs a game member this Minecraft version lacks (" + error
                + "). Retromod skips that drawing from now on, so part of the mod's rendering is missing.");
    }
}
