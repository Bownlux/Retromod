/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;

/** Libraries 26.4 ships in a new shape: oshi 7 replaced {@code oshi.SystemInfo} with providers a factory picks. */
public final class LegacyHostLibraries264 {

    static final String OLD_SYSTEM_INFO = "oshi/SystemInfo";
    static final String PROVIDER = "oshi/spi/SystemInfoProvider";
    private static final String FACTORY = "oshi/spi/SystemInfoFactory";

    private LegacyHostLibraries264() {}

    /** Registers the moves; the 26.4 shim calls this, so 26.3 and older hosts, which ship oshi 6, keep the old class. */
    public static void register(RetromodTransformer t) {
        // 26.3 shipped oshi-core 6, whose SystemInfo 26.4's oshi 7 split into providers; Minecraft 26.4 asks the factory too.
        t.registerClassRedirect(OLD_SYSTEM_INFO, PROVIDER);
        // A new SystemInfo() asks the factory, under either spelling; its getters become calls on the provider interface.
        for (String owner : new String[] {OLD_SYSTEM_INFO, PROVIDER}) {
            t.registerConstructorRedirect(owner, "()V", FACTORY, "create", "()L" + PROVIDER + ";");
        }
    }
}
