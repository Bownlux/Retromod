/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. MIT License.
 */
package com.retromod.core;

import com.retromod.embedder.ModVersionInfo;
import com.retromod.shim.OfflineRegistration;
import com.retromod.shim.ShimRegistry;
import com.retromod.util.McReflect;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An entry point registers every shim step for every mod, yet each mod sees what the CLI registers for its chain. */
class GameRegistrationParityTest {

    private static final String HOST = "26.4";

    private final RetromodTransformer t = RetromodTransformer.getInstance();
    private final ShimRegistry registry = new ShimRegistry();
    private String savedHost;

    @BeforeEach
    void onHost() {
        savedHost = RetromodVersion.TARGET_MC_VERSION;
        RetromodVersion.TARGET_MC_VERSION = HOST;
        ServiceLoader.load(VersionShim.class).forEach(registry::register);
    }

    @AfterEach
    void reset() {
        t.clearRedirectsForTesting();
        RetromodVersion.TARGET_MC_VERSION = savedHost;
        McReflect.setForceNeoForge(false);
    }

    @ParameterizedTest(name = "a Fabric {0} mod on 26.4")
    @ValueSource(strings = {"26.3", "26.2", "26.1", "1.21.11", "1.21.1", "1.20.1"})
    void theFabricGameGivesAModWhatItsCliChainGivesIt(String modVersion) throws Exception {
        // The game registers once, before it reads any mod.
        t.clearRedirectsForTesting();
        GameRegistration.registerFabric(HOST);
        Map<String, String> game = lookups(modVersion, null);
        Map<String, String> gameUnknown = lookups(null, null);

        Map<String, String> cli = cli("fabric", modVersion, null, registry.findShimChain("fabric", modVersion, HOST));
        Map<String, String> cliUnknown = cli("fabric", null, null, registry.findShimsForUnknownSource("fabric", HOST));

        assertTrue(cli.size() > 1000, "the chain and the passes every mod takes register thousands of entries");
        assertEquals(List.of(), causedByTheChain(game, gameUnknown, cli, cliUnknown),
                "a " + modVersion + " mod must find in the game's registration what its CLI chain registers");
    }

    @ParameterizedTest(name = "a NeoForge {0} mod on 26.4")
    @ValueSource(strings = {"26.3", "26.2", "1.21.1"})
    void theNeoForgeGameGivesAModWhatItsCliChainGivesIt(String modVersion, @TempDir Path dir) throws Exception {
        McReflect.setForceNeoForge(true);
        Path jar = neoForgeMod(dir.resolve("probe.jar"), modVersion);
        t.clearRedirectsForTesting();
        RetromodNeoForge.registerTransformRedirects(t);
        Map<String, String> game = lookups(modVersion, jar);
        Map<String, String> gameUnknown = lookups(null, null);

        Map<String, String> cli = cli("neoforge", modVersion, jar,
                registry.findTranslationShims("neoforge", modVersion, HOST, true));
        Map<String, String> cliUnknown = cli("neoforge", null, null, registry.findShimsForUnknownSource("neoforge", HOST));

        assertTrue(cli.size() > 1000, "the chain and the passes every mod takes register thousands of entries");
        assertEquals(List.of(), causedByTheChain(game, gameUnknown, cli, cliUnknown),
                "a NeoForge " + modVersion + " mod must find in the game's registration what its CLI chain registers");
    }

    // The entries the game and the CLI give a tested mod differently, each checked inert, by exact key.
    private static final String KNOWN_INERT_RESOURCE = "/game-registration-known-inert.txt";
    private static final Set<String> KNOWN_INERT = knownInert();

    private static Set<String> knownInert() {
        try (InputStream in = GameRegistrationParityTest.class.getResourceAsStream(KNOWN_INERT_RESOURCE)) {
            assertNotNull(in, "game-registration-known-inert.txt is missing from the test classpath");
            Set<String> keys = new TreeSet<>();
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
                if (!line.isBlank() && !line.startsWith("#")) keys.add(line.strip());
            }
            return keys;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** What the CLI registers for one mod, its version set first as the batch command sets it. */
    private Map<String, String> cli(String loader, String modVersion, Path jar, List<VersionShim> shims) throws Exception {
        t.resetOfflineRegistrations();
        t.setModSourceVersion(modVersion);
        t.setModSourceJar(jar);
        ModVersionInfo info = new ModVersionInfo("fixture", "1.0", modVersion, loader, "1", Set.of(), Set.of(), false);
        OfflineRegistration.register(t, registry, info, HOST, shims);
        return lookups(modVersion, jar);
    }

    @ParameterizedTest(name = "a NeoForge {0} mod on 26.4 takes no Forge step")
    @ValueSource(strings = {"26.3"})
    void theNeoForgeGameKeepsForgeStepsFromANeoForgeMod(String modVersion, @TempDir Path dir) throws Exception {
        McReflect.setForceNeoForge(true);
        Path jar = neoForgeMod(dir.resolve("probe.jar"), modVersion);
        t.clearRedirectsForTesting();
        RetromodNeoForge.registerTransformRedirects(t);

        Map<String, String> unknown = lookups(null, null);
        Map<String, String> mod = lookups(modVersion, jar);

        assertNotEquals(unknown.size(), mod.size(), "a mod of unknown version keeps every step, a known one only its own");
    }

    /** Every table of the transformer that follows steps, as the given mod sees it, keyed by field name and entry. */
    private Map<String, String> lookups(String modVersion, Path jar) throws Exception {
        t.setModSourceVersion(modVersion);
        t.setModSourceJar(jar);
        Map<String, String> seen = new TreeMap<>();
        for (Field field : RetromodTransformer.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers())) continue;
            field.setAccessible(true);
            readTable(seen, field.getName(), field.get(t));
        }
        t.setModSourceVersion(null);
        assertTrue(seen.keySet().stream().anyMatch(key -> key.startsWith("staticFieldBridges ")),
                "the step-aware tables are found by their type");
        return seen;
    }

    private static void readTable(Map<String, String> seen, String name, Object table) throws Exception {
        if (table == null) return;
        String type = table.getClass().getName();
        if (type.endsWith("ShimSteps$StepMap")) {
            Map<?, ?> map = (Map<?, ?>) table;
            // A gate table's get answers every registration; its containsKey follows steps.
            boolean gate = !readBoolean(table, "filterValues");
            for (Object key : new ArrayList<>(map.keySet())) {
                if (gate) {
                    if (map.containsKey(key)) seen.put(name + " " + key, "on");
                } else {
                    Object value = map.get(key);
                    if (value != null) seen.put(name + " " + key, describe(value));
                }
            }
        } else if (type.endsWith("ShimSteps$StepSet")) {
            Set<?> set = (Set<?>) table;
            for (Object element : new ArrayList<>(set)) {
                if (set.contains(element)) seen.put(name + " " + element, "on");
            }
        } else if (table instanceof Map<?, ?> map) {
            // Inherited redirects keep a step set of candidates under each key.
            for (Map.Entry<?, ?> entry : new ArrayList<>(map.entrySet())) {
                Object value = entry.getValue();
                if (value != null && value.getClass().getName().endsWith("ShimSteps$StepSet")) {
                    readTable(seen, name + " " + entry.getKey(), value);
                }
            }
        }
    }

    private static boolean readBoolean(Object owner, String name) throws Exception {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.getBoolean(owner);
    }

    /** A value as text, without the identity hashes and lambda names that differ between two equal registrations. */
    private static String describe(Object value) {
        if (value instanceof byte[] bytes) return "bytes " + bytes.length;
        return String.valueOf(value).replaceAll("\\$\\$Lambda[^,)\\]]*", "\\$\\$Lambda")
                .replaceAll("@[0-9a-f]{4,}", "@");
    }

    private static Path neoForgeMod(Path jar, String modVersion) throws IOException {
        String toml = "modLoader=\"javafml\"\nloaderVersion=\"[1,)\"\nlicense=\"MIT\"\n"
                + "[[mods]]\nmodId=\"parityprobe\"\nversion=\"1.0\"\n"
                + "[[dependencies.parityprobe]]\nmodId=\"minecraft\"\n"
                + "type=\"required\"\nversionRange=\"[" + modVersion + ",)\"\n";
        try (OutputStream out = Files.newOutputStream(jar); JarOutputStream zip = new JarOutputStream(out)) {
            zip.putNextEntry(new JarEntry("META-INF/neoforge.mods.toml"));
            zip.write(toml.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return jar;
    }

    /** The entries the game and the CLI give a mod differently because of which shims reach it. */
    private static List<String> causedByTheChain(Map<String, String> game, Map<String, String> gameUnknown,
            Map<String, String> cli, Map<String, String> cliUnknown) {
        List<String> out = new ArrayList<>();
        Set<String> keys = new TreeSet<>(game.keySet());
        keys.addAll(cli.keySet());
        for (String key : keys) {
            String inGame = game.get(key), inCli = cli.get(key);
            if (java.util.Objects.equals(inGame, inCli) || KNOWN_INERT.contains(key)) continue;
            // An entry both hold for the mod exactly as for one of unknown version, which takes every shim on both
            // paths, differs for another reason.
            boolean sameAsUnknown = java.util.Objects.equals(inGame, gameUnknown.get(key))
                    && java.util.Objects.equals(inCli, cliUnknown.get(key));
            if (sameAsUnknown) continue;
            out.add(key + ": cli " + inCli + ", game " + inGame);
            if (out.size() == 25) break;
        }
        return out;
    }
}
