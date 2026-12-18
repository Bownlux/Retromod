/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testold;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;

/** Reads the running Minecraft version for the cases that only apply from some version on. */
final class OldHost {

    private OldHost() {}

    /** Whether the running Minecraft is older than {@code version}. */
    static boolean before(String version) {
        try {
            Version host = FabricLoader.getInstance().getModContainer("minecraft").orElseThrow().getMetadata().getVersion();
            return host.compareTo(Version.parse(version)) < 0;
        } catch (VersionParsingException | RuntimeException unreadable) {
            return false;
        }
    }
}
