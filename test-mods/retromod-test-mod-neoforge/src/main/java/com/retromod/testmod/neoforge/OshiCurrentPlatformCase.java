/*
 * Retromod Test Mod (NeoForge)
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.neoforge;

import oshi.PlatformEnum;
import oshi.SystemInfo;

import java.util.Locale;

/** Old code that switches on oshi 6's SystemInfo.getCurrentPlatform(), which 26.4's oshi 7 moved to oshi.util.PlatformEnum. */
final class OshiCurrentPlatformCase {

    private OshiCurrentPlatformCase() {}

    static String run() {
        PlatformEnum platform = SystemInfo.getCurrentPlatform();
        // A switch, so the class keeps a table indexed by the enum's ordinals, as c2me's thread priority presets do.
        String family = switch (platform) {
            case LINUX -> "linux";
            case MACOS -> "mac";
            case WINDOWS -> "windows";
            default -> "other";
        };
        String osName = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        boolean known = osName.startsWith("linux") || osName.startsWith("mac") || osName.startsWith("windows");
        if (known && !osName.startsWith(family)) return "fail: the platform is " + platform + " on " + osName;
        String name = platform.getName();
        return name != null && !name.isEmpty() ? "success" : "fail: " + platform + " has no display name";
    }
}
