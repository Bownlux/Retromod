/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import oshi.PlatformEnum;
import oshi.SystemInfo;

import java.util.Locale;

/** Old code that switches on oshi 6's SystemInfo.getCurrentPlatform(), as c2me's thread priority presets do. */
public final class Test206OldCurrentPlatform implements Test {

    @Override
    public String description() {
        return "oshi 6's SystemInfo.getCurrentPlatform() still names the platform the server runs on";
    }

    @Override
    public TestResult run() {
        // 26.4 ships oshi 7, which moved PlatformEnum to oshi.util and the current platform onto the enum.
        PlatformEnum platform = SystemInfo.getCurrentPlatform();
        String expected = expectedFamily(System.getProperty("os.name", "").toLowerCase(Locale.ROOT));
        // A switch, so the class keeps a table indexed by the enum's ordinals as c2me's does.
        String family = switch (platform) {
            case LINUX -> "linux";
            case MACOS -> "macos";
            case WINDOWS -> "windows";
            default -> "other";
        };
        if (expected != null && !expected.equals(family)) {
            return TestResult.fail("the platform is " + platform + " (" + family + ") on " + System.getProperty("os.name"));
        }
        String name = platform.getName();
        return name != null && !name.isEmpty() ? TestResult.success() : TestResult.fail(platform + " has no display name");
    }

    // The family the JVM reports, for the three platforms the test servers run on; null for any other.
    private static String expectedFamily(String osName) {
        if (osName.startsWith("linux")) return "linux";
        if (osName.startsWith("mac")) return "macos";
        if (osName.startsWith("windows")) return "windows";
        return null;
    }
}
