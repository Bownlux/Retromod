/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.inplace;

import com.retromod.core.ReleaseNameJars;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * On NeoForge 26.4, a 26.3 build whose range reaches 26.4 loads as it is on its first launch, because NeoForge accepts
 * it, while Retromod's entry point translates it into the cache. From the next launch the copy is served and the
 * original held back. A real 26.4 build with the same range is left alone.
 */
class OlderBuildInHostRangeDiscoveryTest {

    private static final String HOST = "26.4";
    private static final String NEOFORGE_BUILD = "26.4.0.0-beta";

    @TempDir
    Path tmp;

    @Test
    @DisplayName("a [26.3,26.4] 26.3 build waits visibly, then its translation is served")
    void olderBuildIsServedFromTheSecondLaunch() throws IOException {
        Path mods = tmp.resolve("game").resolve("mods");
        Path old = ReleaseNameJars.neoForgeMod(mods.resolve("particlerain-4.0.4+26.3-neoforge.jar"), "particlerain", "[26.3,26.4]",
                ReleaseNameJars.classes(Map.of("mod/Renderer", new String[] {ReleaseNameJars.GONE_CLASS})));
        ReleaseNameJars.neoForgeMod(mods.resolve("gamma-utils-26.4.jar"), "gammautils", "[26.3,26.4]",
                ReleaseNameJars.classes(Map.of("mod/Screen", new String[] {ReleaseNameJars.NEW_CLASS})));

        DiscoveryEngine.Outcome first = discover();
        assertEquals(List.of(), first.hide(), "NeoForge accepts the range, so nothing is held back on the first launch");
        InPlaceStatus status = InPlaceStatus.read(first.statusFile());
        assertEquals(List.of(DiscoveryEngine.absolute(old)),
                status.pending().stream().map(InPlaceStatus.Source::source).toList(),
                "only the 26.3 build waits for translation");

        assertEquals(1, translate(first));

        DiscoveryEngine.Outcome second = discover();
        assertEquals(List.of(old), second.hide(), "the original is held back once its copy is ready");
        assertEquals(1, second.serveFiles().size());
        assertTrue(second.serveFiles().get(0).startsWith(tmp.resolve("game").toRealPath().resolve("retromod-cache")));
    }

    private DiscoveryEngine.Outcome discover() throws IOException {
        Path game = tmp.resolve("game");
        List<Path> listing;
        try (Stream<Path> files = Files.list(game.resolve("mods"))) {
            listing = files.sorted().toList();
        }
        return DiscoveryEngine.run(new DiscoveryEngine.Request(game, game.resolve("mods"), listing, "neoforge", HOST,
                NEOFORGE_BUILD, ForgeModMetadata.NEOFORGE_TOML, DiscoveryEngine.ServeStyle.FILES, new Properties(),
                null));
    }

    /** Runs the entry point's translation step with a translator that copies the jar, as a real one rewrites it. */
    private static int translate(DiscoveryEngine.Outcome outcome) {
        Properties properties = new Properties();
        properties.setProperty(InPlaceStatus.MODE_PROPERTY, InPlaceStatus.MODE_IN_PLACE);
        properties.setProperty(InPlaceStatus.STATUS_PROPERTY, outcome.statusFile().toString());
        InPlaceLaunch launch = InPlaceLaunch.decide(outcome.statusFile().getParent(), properties);
        InPlaceLaunch.Translator copy = (source, outputDir) -> {
            Path out = outputDir.resolve(TranslatedModCache.safeBaseName(source.getFileName().toString())
                    + "-retromod.jar");
            return Files.copy(source, out, StandardCopyOption.REPLACE_EXISTING);
        };
        return launch.translatePending(HOST, () -> copy);
    }
}
