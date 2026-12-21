/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.inplace;

import com.retromod.core.ForgeModTransformer;
import com.retromod.core.ModVersionDetector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.embedder.ModVersionInfo;
import com.retromod.util.McReflect;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.jar.JarFile;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** A Forge or NeoForge jar pinned to 26.4 is refused by a 26.4.1 loader, so in-place loading translates it. */
class OlderPatchPinTest {

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;
    private final boolean savedForge = McReflect.isForceForge();
    private final boolean savedNeoForge = McReflect.isForceNeoForge();

    @TempDir
    Path tmp;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        McReflect.setForceForge(savedForge);
        McReflect.setForceNeoForge(savedNeoForge);
        ModVersionDetector.setDefaultPreferredLoader(null);
        transformer.setModSourceVersion(null);
        transformer.clearRedirectsForTesting();
    }

    @ParameterizedTest(name = "{0} below {1}: {2}")
    @CsvSource(delimiter = ';', value = {
            "[26.4]; 26.4.1; true",
            "[26.4,26.4.1); 26.4.1; true",
            "(,26.4.1); 26.4.1; true",
            "[26.3],[26.4]; 26.4.1; true",
            "[26.4,26.4.1]; 26.4.1; false",
            "[26.4,); 26.4.1; false",
            "[26.4],[26.5,); 26.4.1; false",
            "26.4; 26.4.1; false",
            "[26.4; 26.4.1; false"})
    @DisplayName("Only a readable range that ends before the version lies below it")
    void rangesBelowAVersion(String range, String version, boolean below) {
        assertEquals(below, MavenVersionRange.certainlyBelow(range, version));
    }

    @ParameterizedTest(name = "{0}, read as {1}, on {2}: {3}")
    @CsvSource(delimiter = ';', value = {
            "[26.4]; 26.4; 26.4.1; true",
            "[26.4,26.4.1); 26.4; 26.4.1; true",
            "[26.4,); 26.4; 26.4.1; false",
            "[26.4]; 26.4; 26.4; false",
            "26.4; 26.4; 26.4.1; false",
            "[26.3]; 26.3; 26.4.1; false",
            "[1.20]; 1.20; 1.20.1; true",
            "[1.21]; 1.21.1; 1.21.1; false"})
    @DisplayName("A pin below the host on the host's own release counts, and a release the loader takes as its own does not")
    void pinsOnTheHostsRelease(String range, String readAs, String host, boolean refused) {
        assertEquals(refused, OlderPatchPin.refusedOnHost(facts(range, "required"), info(readAs), host));
    }

    @Test
    @DisplayName("An incompatible Minecraft entry is not a pin")
    void incompatibleEntryIsNotAPin() {
        assertFalse(OlderPatchPin.refusedOnHost(facts("[26.4]", "incompatible"), info("26.4"), "26.4.1"));
    }

    @Test
    @DisplayName("NeoForge reads neoforge.mods.toml from 1.20.5 and mods.toml before")
    void neoForgeHostToml() {
        assertEquals(ForgeModMetadata.FORGE_TOML, OlderPatchPin.neoForgeHostToml("1.20.4"));
        assertEquals(ForgeModMetadata.NEOFORGE_TOML, OlderPatchPin.neoForgeHostToml("1.20.5"));
        assertEquals(ForgeModMetadata.NEOFORGE_TOML, OlderPatchPin.neoForgeHostToml("26.4.1"));
    }

    @ParameterizedTest(name = "{0} {1}")
    @CsvSource({"neoforge, 26.4.1.4-beta", "forge, 68.0.1"})
    @DisplayName("On 26.4.1 a [26.4] jar is held back and translated, and jars the loader accepts are left alone")
    void pinnedJarIsTranslatedOn2641(String loader, String build) throws Exception {
        Path game = Files.createDirectories(tmp.resolve("game"));
        Path pinned = mod(game, loader, "pinned", "[26.4]");
        Path open = mod(game, loader, "open", "[26.4,)");
        Path native2641 = mod(game, loader, "native", "[26.4.1]");

        DiscoveryEngine.Outcome first = discover(game, loader, "26.4.1", build);

        assertEquals(List.of(pinned), first.hide(), "the loader refuses the pin, so only that jar is held back");
        assertEquals(List.of(DiscoveryEngine.absolute(pinned)), pendingSources(first),
                "the open range and the 26.4.1 jar load as they are");

        assertEquals(1, translate(first, loader, "26.4.1"));
        DiscoveryEngine.Outcome second = discover(game, loader, "26.4.1", build);

        assertEquals(List.of(pinned), second.hide());
        Path served = onlyServed(second);
        String toml = hostToml(loader);
        try (JarFile copy = new JarFile(served.toFile())) {
            assertTrue(ForgeModMetadata.loaderWouldLoad(ForgeModMetadata.read(copy, toml), toml, "26.4.1", build),
                    "the loader accepts the translated copy");
        }
        assertFalse(InPlaceStatus.read(second.statusFile()).isHidden(open));
        assertFalse(InPlaceStatus.read(second.statusFile()).isHidden(native2641));
    }

    @Test
    @DisplayName("On NeoForge 1.21.1, which runs 1.21 mods as its own, a [1.21] jar is left alone")
    void loaderAcceptedReleaseIsLeftAlone() throws Exception {
        Path game = Files.createDirectories(tmp.resolve("game"));
        mod(game, "neoforge", "accepted", "[1.21]");

        DiscoveryEngine.Outcome outcome = discover(game, "neoforge", "1.21.1", "21.1.200");

        assertEquals(List.of(), outcome.hide());
        assertEquals(List.of(), pendingSources(outcome));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({"neoforge", "forge"})
    @DisplayName("The rewrite flow's check takes the same [26.4] jar as old, and leaves the open range alone")
    void rewriteFlowAgrees(String loader) throws Exception {
        Path game = Files.createDirectories(tmp.resolve("game"));
        Path pinned = mod(game, loader, "pinned", "[26.4]");
        Path open = mod(game, loader, "open", "[26.4,)");
        RetromodVersion.TARGET_MC_VERSION = "26.4.1";
        ModVersionDetector.setDefaultPreferredLoader(loader);
        String toml = loader.equals("neoforge") ? OlderPatchPin.neoForgeHostToml("26.4.1") : ForgeModMetadata.FORGE_TOML;
        ModVersionDetector detector = new ModVersionDetector();

        ModVersionInfo pinnedInfo = detector.detectVersion(pinned);
        assertFalse(pinnedInfo.needsTransformation("26.4.1"), "the version check alone reads the pin as current");
        assertTrue(OlderPatchPin.refusedOnHost(pinned, pinnedInfo, "26.4.1", toml));
        assertFalse(OlderPatchPin.refusedOnHost(open, detector.detectVersion(open), "26.4.1", toml));
    }

    private static Optional<ForgeModMetadata> facts(String range, String type) {
        String toml = "modLoader=\"javafml\"\nloaderVersion=\"[1,)\"\n[[mods]]\nmodId=\"probe\"\nversion=\"1.0\"\n"
                + "[[dependencies.probe]]\nmodId=\"minecraft\"\ntype=\"" + type + "\"\nversionRange=\"" + range + "\"\n";
        return Optional.of(ForgeModMetadata.parse(ForgeModMetadata.NEOFORGE_TOML, toml, null));
    }

    private static ModVersionInfo info(String version) {
        return new ModVersionInfo("probe", "1.0", version, "neoforge", null, Set.of(), Set.of(), false);
    }

    private static Path mod(Path game, String loader, String id, String range) throws IOException {
        Path file = game.resolve("mods").resolve(id + ".jar");
        return loader.equals("neoforge") ? TestModJars.neoForgeMod(file, id, "1.0.0", range)
                : TestModJars.forgeMod(file, id, "1.0.0", range);
    }

    private static String hostToml(String loader) {
        return loader.equals("neoforge") ? ForgeModMetadata.NEOFORGE_TOML : ForgeModMetadata.FORGE_TOML;
    }

    private static DiscoveryEngine.Outcome discover(Path game, String loader, String host, String build)
            throws IOException {
        List<Path> listing;
        try (Stream<Path> files = Files.list(game.resolve("mods"))) {
            listing = files.sorted().toList();
        }
        boolean neoForge = loader.equals("neoforge");
        return DiscoveryEngine.run(new DiscoveryEngine.Request(game, game.resolve("mods"), listing, loader, host,
                build, hostToml(loader), neoForge ? DiscoveryEngine.ServeStyle.FILES : DiscoveryEngine.ServeStyle.FOLDER,
                new Properties(), (level, message) -> { }));
    }

    private static List<String> pendingSources(DiscoveryEngine.Outcome outcome) throws IOException {
        return InPlaceStatus.read(outcome.statusFile()).pending().stream().map(InPlaceStatus.Source::source).toList();
    }

    /** Runs the entry point's translation step with the transformer the game uses. */
    private int translate(DiscoveryEngine.Outcome outcome, String loader, String host) {
        McReflect.setForceForge(loader.equals("forge"));
        McReflect.setForceNeoForge(loader.equals("neoforge"));
        ModVersionDetector.setDefaultPreferredLoader(loader);
        RetromodVersion.TARGET_MC_VERSION = host;
        Properties properties = new Properties();
        properties.setProperty(InPlaceStatus.MODE_PROPERTY, InPlaceStatus.MODE_IN_PLACE);
        properties.setProperty(InPlaceStatus.STATUS_PROPERTY, outcome.statusFile().toString());
        return InPlaceLaunch.decide(outcome.statusFile().getParent(), properties).translatePending(host,
                () -> (InPlaceLaunch.LinkingTranslator) new ForgeModTransformer(host)::translateOrThrow);
    }

    private static Path onlyServed(DiscoveryEngine.Outcome outcome) throws IOException {
        List<Path> served = new ArrayList<>(outcome.serveFiles());
        if (outcome.serveFolder() != null) {
            try (Stream<Path> files = Files.list(outcome.serveFolder())) {
                served.addAll(files.toList());
            }
        }
        assertEquals(1, served.size(), "one translated copy is served: " + served);
        return served.get(0);
    }
}
