/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import com.retromod.shim.ShimRegistry;
import com.retromod.shim.neoforge.NeoForge_26_3_to_26_4;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** NeoForge mods built for 26.3 whose metadata named a version with no shim chain, so 26.4 translated none of their code. */
class NeoForge263SourceVersionTest {

    private final String previousHost = RetromodVersion.TARGET_MC_VERSION;

    @TempDir
    Path directory;

    @BeforeEach
    void host() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
    }

    @AfterEach
    void reset() {
        RetromodVersion.TARGET_MC_VERSION = previousHost;
    }

    @Test
    void aMinecraftRangeOpeningOnTheReleasesPrereleasesReadsAsTheRelease() throws Exception {
        // Balm and Waystones declare [26.3-,26.4): from 26.3's first prerelease up to 26.4.
        String toml = """
                modLoader="javafml"
                loaderVersion="[1,)"
                [[mods]]
                modId="balm"
                version="26.3.0.4"
                [[dependencies.balm]]
                modId="minecraft"
                type="required"
                versionRange="[26.3-,26.4)"
                """;

        assertEquals("26.3", detect("balm-neoforge-26.3-26.3.0.4.jar", toml, null));
    }

    @Test
    void aModsOwn26xVersionInTheManifestStillReachesThe264Chain() throws Exception {
        // Jade names no minecraft dependency, and its manifest's Implementation-Version is its own 26.3.5.
        String toml = """
                modLoader="javafml"
                loaderVersion="*"
                [[mods]]
                modId="jade"
                version="${file.jarVersion}"
                [[dependencies.jade]]
                modId="neoforge"
                versionRange="[26.3-beta, )"
                """;
        String detected = detect("Jade-mc26.3-NeoForge-26.3.5.jar", toml, "26.3.5+neoforge");
        ShimRegistry registry = new ShimRegistry();
        registry.register(new NeoForge_26_3_to_26_4());

        List<VersionShim> chain = registry.findShimChain("neoforge", detected, "26.4");

        assertEquals(1, chain.size(), "a mod detected as " + detected + " got no chain to 26.4");
        assertEquals(NeoForge_26_3_to_26_4.class, chain.get(0).getClass());
    }

    @Test
    void listedAndOlderVersionsKeepTheirOwnResolution() {
        assertEquals("26.3", ShimRegistry.resolveVersion("26.3.5"));
        assertEquals("26.3", ShimRegistry.resolveVersion("26.3.1"));
        assertEquals("26.3", ShimRegistry.resolveVersion("26.3.0.37"), "a NeoForge build read as the Minecraft version");
        assertEquals("26.3", ShimRegistry.resolveVersion("26.3.0.37-beta"), "the same build as its range writes it");
        assertEquals("26.4", ShimRegistry.resolveVersion("26.4"));
        assertEquals("1.20.7", ShimRegistry.resolveVersion("1.20.7"), "the 1.x table stays exact");
    }

    private String detect(String fileName, String toml, String implementationVersion) throws Exception {
        Path jar = directory.resolve(fileName);
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().putValue("Manifest-Version", "1.0");
        if (implementationVersion != null) {
            manifest.getMainAttributes().putValue("Implementation-Version", implementationVersion);
        }
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar), manifest)) {
            out.putNextEntry(new JarEntry("META-INF/neoforge.mods.toml"));
            out.write(toml.getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        return new ModVersionDetector().detectVersion(jar).targetMcVersion();
    }
}
