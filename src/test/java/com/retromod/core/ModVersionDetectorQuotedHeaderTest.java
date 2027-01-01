/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A dependency header written as one quoted key, as YetAnotherConfigLib writes it, still starts its own block for the version readers. */
class ModVersionDetectorQuotedHeaderTest {

    @Test
    @DisplayName("a quoted neoforge entry written first does not lend its range to Minecraft")
    void quotedHeadersKeepEachRangeWithItsEntry() {
        String toml = """
                modLoader = "javafml"
                loaderVersion = "[1,)"
                [[mods]]
                    modId = "quotedmod"
                [["dependencies.quotedmod"]]
                    modId = "neoforge"
                    versionRange = "[26.1.0.1-beta,)"
                [["dependencies.quotedmod"]]
                    modId = "minecraft"
                    versionRange = "[26.1,26.2)"
                """;

        assertEquals("[26.1,26.2)", ModVersionDetector.minecraftVersionRange(toml),
                "the neoforge range written first is not the Minecraft range");
    }

    @Test
    @DisplayName("a quoted forge entry written after the minecraft entry still names the Forge build the mod needs")
    void quotedForgeRangeAfterMinecraft(@TempDir Path directory) throws Exception {
        Path jar = directory.resolve("quoted-fixture.jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            out.putNextEntry(new JarEntry("META-INF/mods.toml"));
            out.write("""
                    modLoader="javafml"
                    loaderVersion="[1,)"
                    [[mods]]
                        modId="quotedfloor"
                        version="1.0"
                    [["dependencies.quotedfloor"]]
                        modId="minecraft"
                        mandatory=true
                        versionRange="[1.20,1.21)"
                    [["dependencies.quotedfloor"]]
                        modId="forge"
                        mandatory=true
                        versionRange="[47,)"
                    """.getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }

        assertEquals("1.20.1", new ModVersionDetector().buildVersion(jar, "1.20"),
                "Forge 47 is the loader for Minecraft 1.20.1, so the build is at least that");
    }
}
