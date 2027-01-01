/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.inplace;

import com.retromod.core.ForgeModTransformer;
import com.retromod.core.ModVersionDetector;
import com.retromod.core.SyntheticLibraries;
import com.retromod.embedder.ModVersionInfo;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Zoomify 2.17.2's real neoforge.mods.toml, written as inline arrays, read and relaxed for NeoForge 26.4.1. */
class ZoomifyInlineTomlTest {

    private static final Path ZOOMIFY = Path.of(System.getProperty("user.home"),
            "Development/Minecraft/RetroMod/.retromod-work/poc-changedb/corpus/dl/zoomify-2.17.2+mc26.1.2-universal.jar");
    private static final String HOST = "26.4.1";
    private static final String NEOFORGE_BUILD = "26.4.1.4-beta";

    @Test
    @DisplayName("the real jar reads as Zoomify for Minecraft 26.1, which NeoForge 26.4.1 refuses as it is")
    void readsTheRealJar() throws Exception {
        assumeTrue(Files.isRegularFile(ZOOMIFY), ZOOMIFY + " is local test material");

        ModVersionInfo info = new ModVersionDetector().preferring("neoforge").detectVersion(ZOOMIFY);
        Optional<ForgeModMetadata> facts;
        try (JarFile jar = new JarFile(ZOOMIFY.toFile())) {
            facts = ForgeModMetadata.read(jar, ForgeModMetadata.NEOFORGE_TOML);
        }

        assertEquals("zoomify", info.modId());
        assertEquals("26.1", info.targetMcVersion(), "read from the minecraft range, not guessed from the file name");
        assertEquals(List.of("zoomify"), facts.orElseThrow().modIds());
        assertFalse(ForgeModMetadata.loaderWouldLoad(facts, ForgeModMetadata.NEOFORGE_TOML, HOST, NEOFORGE_BUILD),
                "[26.1,26.2) leaves out 26.4.1, so in-place loading holds the jar back");
    }

    @Test
    @DisplayName("the in-game and offline relaxations of the real toml are both ones NeoForge 26.4.1 takes")
    void relaxedRealTomlLoads(@TempDir Path directory) throws Exception {
        assumeTrue(Files.isRegularFile(ZOOMIFY), ZOOMIFY + " is local test material");
        String toml;
        try (JarFile jar = new JarFile(ZOOMIFY.toFile())) {
            toml = new String(jar.getInputStream(jar.getEntry(ForgeModMetadata.NEOFORGE_TOML)).readAllBytes(),
                    StandardCharsets.UTF_8);
        }
        Path source = directory.resolve("zoomify-toml.jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(source))) {
            out.putNextEntry(new JarEntry(ForgeModMetadata.NEOFORGE_TOML));
            out.write(toml.getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }

        Path translated = new ForgeModTransformer(HOST).translateOrThrow(source,
                Files.createDirectory(directory.resolve("staging")), SyntheticLibraries.NONE);
        String inGame;
        try (JarFile jar = new JarFile(translated.toFile())) {
            inGame = new String(jar.getInputStream(jar.getEntry(ForgeModMetadata.NEOFORGE_TOML)).readAllBytes(),
                    StandardCharsets.UTF_8);
        }
        String offline = ForgeModTransformer.relaxDependencies(toml);

        assertTrue(inGame.contains("dependencies.zoomify = [{modId = 'minecraft', type = 'required', versionRange = '[26.4.1,)'}, "
                + "{modId = 'yet_another_config_lib_v3', type = 'optional', versionRange = '[0,)'}, "
                + "{modId = 'controlify', type = 'optional', versionRange = '[0,)', side = 'CLIENT'}]"), inGame);
        assertTrue(offline.contains("versionRange = '[26.1,)'"), offline);
        for (String relaxed : List.of(inGame, offline)) {
            assertTrue(ForgeModMetadata.loaderWouldLoad(
                    Optional.of(ForgeModMetadata.parse(ForgeModMetadata.NEOFORGE_TOML, relaxed, null)),
                    ForgeModMetadata.NEOFORGE_TOML, HOST, NEOFORGE_BUILD), relaxed);
        }
    }
}
