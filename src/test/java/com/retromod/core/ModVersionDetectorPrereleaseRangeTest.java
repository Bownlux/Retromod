/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import com.retromod.embedder.ModVersionInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Hold My Items declares {@code "minecraft": "~1.21.11-"} (#281); Waystones and Balm for NeoForge 26.3 declare {@code [26.3-,26.4)}. */
class ModVersionDetectorPrereleaseRangeTest {

    @Test
    void dropsFabricsPrereleaseMarkerFromTheMinecraftRange(@TempDir Path directory) throws Exception {
        assertEquals("1.21.11", detect(directory, "~1.21.11-").targetMcVersion(),
                "the trailing hyphen only admits prereleases, and kept it hid the version from the shim chain");
    }

    @Test
    void keepsAPrereleaseVersionThatHasASuffix(@TempDir Path directory) throws Exception {
        assertEquals("1.21.11-rc.1", detect(directory, ">=1.21.11-rc.1").targetMcVersion());
    }

    @Test
    void dropsTheMarkerFromANeoForgeRange(@TempDir Path directory) throws Exception {
        // Waystones and Balm for 26.3 declare [26.3-,26.4), which left them with no 26.3 to 26.4 chain.
        String previous = RetromodVersion.TARGET_MC_VERSION;
        try {
            RetromodVersion.TARGET_MC_VERSION = "26.4";
            for (String range : new String[] {"[26.3-,26.4)", "[26.3-, 26.4)", "[26.3-,)"}) {
                assertEquals("26.3", detectToml(directory, range).targetMcVersion(), range);
            }
            RetromodVersion.TARGET_MC_VERSION = "26.3";
            assertEquals("26.3", detectToml(directory, "[26.3-,26.4)").targetMcVersion(), "the range still holds 26.3");
        } finally {
            RetromodVersion.TARGET_MC_VERSION = previous;
        }
    }

    @Test
    void dropsMavensPrereleaseMarkerFromANeoForgeMinecraftRange(@TempDir Path directory) throws Exception {
        assertEquals("26.3", detectToml(directory, "[26.3-,26.4)").targetMcVersion(),
                "a NeoForge mod built for 26.3 must reach the 26.3 to 26.4 shims on a 26.4 host");
        assertEquals("26.3", detectToml(directory, "[26.3-, 26.4)").targetMcVersion());
    }

    @Test
    void keepsANeoForgePrereleaseBoundThatHasASuffix(@TempDir Path directory) throws Exception {
        assertEquals("26.3-rc-1", detectToml(directory, "[26.3-rc-1,)").targetMcVersion());
    }

    private static ModVersionInfo detectToml(Path directory, String range) throws Exception {
        Path jar = directory.resolve("fixture-neoforge.jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            out.putNextEntry(new JarEntry("META-INF/neoforge.mods.toml"));
            out.write(("""
                    modLoader="javafml"
                    loaderVersion="[1,)"
                    license="MIT"
                    [[mods]]
                    modId="fixture"
                    version="1.0"
                    [[dependencies.fixture]]
                    modId="minecraft"
                    type="required"
                    versionRange="%s"
                    """.formatted(range)).getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        return new ModVersionDetector().detectVersion(jar);
    }

    private static ModVersionInfo detect(Path directory, String range) throws Exception {
        Path jar = directory.resolve("fixture.jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            out.putNextEntry(new JarEntry("fabric.mod.json"));
            out.write(("{\"schemaVersion\":1,\"id\":\"fixture\",\"version\":\"1.0\","
                    + "\"depends\":{\"minecraft\":\"" + range + "\"}}").getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        return new ModVersionDetector().detectVersion(jar);
    }
}
