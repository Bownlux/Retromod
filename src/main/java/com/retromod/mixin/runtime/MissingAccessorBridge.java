/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin.runtime;

import com.retromod.shim.common.embedded.LegacyLog;

/** Reports, once per accessor, that a mod's accessor or invoker for a game member this version removed now does nothing. */
public final class MissingAccessorBridge {
    private MissingAccessorBridge() {}

    /** Logs the first call of one replaced accessor; {@code accessor} names the mod's method and what it read. */
    public static void report(String accessor) {
        LegacyLog.warnOnce(accessor, accessor + ", which this Minecraft version no longer has. It returns an empty value,"
                + " so the part of the mod that uses it does nothing.");
    }
}
