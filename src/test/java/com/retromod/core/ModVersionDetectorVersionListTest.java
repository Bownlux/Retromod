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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A Fabric mod may list several Minecraft versions; Fabric loads it when any one of them matches. */
class ModVersionDetectorVersionListTest {

    @Test
    void aModThatListsTheRunningVersionIsLeftAlone(@TempDir Path directory) throws Exception {
        // Hotwire declares exactly this list.
        ModVersionInfo info = detect(directory, "[\"~26.1\", \"~26.2\", \"~26.3\"]");

        assertEquals("26.3", info.targetMcVersion(), "the newest listed version is what the code was last built for");
        assertFalse(info.needsTransformation("26.3"), "a mod made for 26.3 is not translated on 26.3");
        assertFalse(info.needsTransformation("26.2"), "nor on 26.2, which it also lists");
    }

    @Test
    void aListOfOlderVersionsStillTranslatesFromTheNewestOne(@TempDir Path directory) throws Exception {
        ModVersionInfo info = detect(directory, "[\"1.20.1\", \">=1.20.2 <1.20.5\"]");

        assertEquals("1.20.2", info.targetMcVersion());
        assertTrue(info.needsTransformation("26.3"));
    }

    private static ModVersionInfo detect(Path directory, String minecraftList) throws Exception {
        Path jar = directory.resolve("fixture.jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            out.putNextEntry(new JarEntry("fabric.mod.json"));
            out.write(("{\"schemaVersion\":1,\"id\":\"fixture\",\"version\":\"1.0\","
                    + "\"depends\":{\"minecraft\":" + minecraftList + "}}").getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        return new ModVersionDetector().detectVersion(jar);
    }
}
