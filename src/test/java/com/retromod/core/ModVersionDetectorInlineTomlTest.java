/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import com.retromod.embedder.ModVersionInfo;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A toml in the inline array form gives the mod id and Minecraft version the table form gives. */
class ModVersionDetectorInlineTomlTest {

    @Test
    @DisplayName("Zoomify's inline arrays give its mod id, its version, and the Minecraft version its range starts at")
    void zoomifyInlineArrays(@TempDir Path directory) throws Exception {
        // No version in the file name, so nothing but the toml can name 26.1.
        Path jar = jar(directory, "META-INF/neoforge.mods.toml", ModsTomlEntriesTest.ZOOMIFY);

        ModVersionInfo info = new ModVersionDetector().detectVersion(jar);

        assertEquals("neoforge", info.modLoaderType());
        assertEquals("zoomify", info.modId());
        assertEquals("2.17.2+mc26.1.2", info.modVersion());
        assertEquals("26.1", info.targetMcVersion());
        assertEquals("[26.1,26.2)", ModVersionDetector.minecraftVersionRange(ModsTomlEntriesTest.ZOOMIFY));
    }

    @Test
    @DisplayName("a NeoForge range written inline in single quotes names the Minecraft version when no minecraft entry does")
    void inlineNeoForgeRange(@TempDir Path directory) throws Exception {
        Path jar = jar(directory, "META-INF/neoforge.mods.toml", """
                modLoader = 'javafml'
                loaderVersion = '[4,)'
                mods = [{modId = 'loaderonly', version = '1.0'}]
                dependencies.loaderonly = [{modId = 'neoforge', type = 'required', versionRange = '[21.1.79,)'}]
                """);

        assertEquals("1.21.1", new ModVersionDetector().detectVersion(jar).targetMcVersion(),
                "NeoForge 21.1.79 is the loader for Minecraft 1.21.1");
    }

    @Test
    @DisplayName("a double-quoted array listing neoforge before minecraft gives each entry its own range")
    void doubleQuotedArrayKeepsEachRangeWithItsEntry() {
        // Repurposed Structures 7.8.5's shape: [[mods]] and [[mixins]] tables, then the dependencies inline.
        String toml = """
                modLoader="javafml"
                loaderVersion="[4,)"
                [[mods]]
                    modId="repurposed_structures"
                [[mixins]]
                    config = "repurposed_structures-neoforge.mixins.json"
                [dependencies]
                "repurposed_structures" = [
                    { modId = "neoforge", type = "required", versionRange = "[26.3.0.37-beta,)", ordering = "NONE", side = "BOTH" },
                    { modId = "minecraft", type = "required", versionRange = "[26.3,)", ordering = "NONE", side = "BOTH" },
                ]
                """;

        assertEquals("[26.3,)", ModVersionDetector.minecraftVersionRange(toml),
                "the neoforge range written first is not the Minecraft range");
    }

    @Test
    @DisplayName("a forge range written inline after the minecraft entry still names the Forge build the mod needs")
    void inlineForgeRangeAfterMinecraft(@TempDir Path directory) throws Exception {
        Path jar = jar(directory, "META-INF/mods.toml", """
                modLoader="javafml"
                loaderVersion="[1,)"
                mods = [{ modId = "forgefloor", version = "1.0" }]
                dependencies.forgefloor = [
                    { modId = "minecraft", mandatory = true, versionRange = "[1.20,1.21)" },
                    { modId = "forge", mandatory = true, versionRange = "[47,)" },
                ]
                """);

        assertEquals("1.20.1", new ModVersionDetector().buildVersion(jar, "1.20"),
                "Forge 47 is the loader for Minecraft 1.20.1, so the build is at least that");
    }

    private static Path jar(Path directory, String entry, String toml) throws Exception {
        Path jar = directory.resolve("inline-fixture.jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            out.putNextEntry(new JarEntry(entry));
            out.write(toml.getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        return jar;
    }
}
