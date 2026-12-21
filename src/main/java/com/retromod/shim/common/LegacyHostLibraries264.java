/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;

/** Libraries 26.4 ships in a new shape: oshi 7's providers replace {@code oshi.SystemInfo}, and {@code PlatformEnum} moved. */
public final class LegacyHostLibraries264 {

    static final String OLD_SYSTEM_INFO = "oshi/SystemInfo";
    static final String PROVIDER = "oshi/spi/SystemInfoProvider";
    private static final String FACTORY = "oshi/spi/SystemInfoFactory";
    static final String OLD_PLATFORM = "oshi/PlatformEnum";
    static final String PLATFORM = "oshi/util/PlatformEnum";

    private LegacyHostLibraries264() {}

    /** Registers the moves; the 26.4 shim calls this, so 26.3 and older hosts, which ship oshi 6, keep the old class. */
    public static void register(RetromodTransformer t) {
        // 26.3 shipped oshi-core 6, whose SystemInfo 26.4's oshi 7 split into providers; Minecraft 26.4 asks the factory too.
        t.registerClassRedirect(OLD_SYSTEM_INFO, PROVIDER);
        // A new SystemInfo() asks the factory, under either spelling; its getters become calls on the provider interface.
        for (String owner : new String[] {OLD_SYSTEM_INFO, PROVIDER}) {
            t.registerConstructorRedirect(owner, "()V", FACTORY, "create", "()L" + PROVIDER + ";");
        }
        // oshi 7 moved the platform enum to oshi.util with the same constants (it added DRAGONFLYBSD), and the current
        // platform became the enum's own static getCurrentPlatform().
        t.registerClassRedirect(OLD_PLATFORM, PLATFORM);
        for (String owner : new String[] {OLD_SYSTEM_INFO, PROVIDER}) {
            for (String platform : new String[] {OLD_PLATFORM, PLATFORM}) {
                t.registerMethodRedirect(owner, "getCurrentPlatform", "()L" + platform + ";", PLATFORM, "getCurrentPlatform",
                        "()L" + PLATFORM + ";");
            }
        }
    }
}
