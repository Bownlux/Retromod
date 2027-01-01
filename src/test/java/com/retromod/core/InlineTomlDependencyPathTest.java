/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import com.retromod.aot.AotCompiler;
import com.retromod.cli.RetromodCli;
import com.retromod.embedder.ModVersionInfo;
import com.retromod.shim.ShimRegistry;
import com.retromod.util.McReflect;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Every transform path, outer jar and jar-in-jar, relaxes a toml written in the inline array form so the loader takes it. */
class InlineTomlDependencyPathTest {

    private static final String NESTED = "META-INF/jarjar/nested.jar";
    private static final String METADATA_PATCH = "CLI metadata patch";
    private static final Pattern OPEN_RANGE = Pattern.compile("^\\[([^,\\[\\]()]+),\\)$");

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private Field cliTarget;
    private String savedCliTarget;
    private String savedTarget;

    @BeforeEach
    void saveTargets() throws Exception {
        cliTarget = RetromodCli.class.getDeclaredField("TARGET_MC_VERSION");
        cliTarget.setAccessible(true);
        savedCliTarget = (String) cliTarget.get(null);
        savedTarget = RetromodVersion.TARGET_MC_VERSION;
        transformer.clearRedirectsForTesting();
    }

    @AfterEach
    void restoreTargets() throws Exception {
        cliTarget.set(null, savedCliTarget);
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        McReflect.setForceNeoForge(false);
        transformer.clearRedirectsForTesting();
        transformer.clearJarClassBytesProvider();
    }

    @ParameterizedTest(name = "NeoForge 26.1 on {0}")
    @ValueSource(strings = {"26.3", "26.4.1"})
    @DisplayName("Zoomify's one-line, single-quoted arrays come out relaxed from every path")
    void zoomifyShapeOnEveryPath(String target, @TempDir Path directory) throws Exception {
        assertEveryPathRelaxes(target, ForgeTomlChoice.NEOFORGE_TOML, ModsTomlEntriesTest.ZOOMIFY, directory);
    }

    @ParameterizedTest(name = "Forge 1.20.1 on {0}")
    @ValueSource(strings = {"1.21.1", "26.4.1"})
    @DisplayName("A multi-line Forge array with mandatory keys comes out relaxed from every path")
    void forgeShapeOnEveryPath(String target, @TempDir Path directory) throws Exception {
        assertEveryPathRelaxes(target, ForgeTomlChoice.FORGE_TOML, INLINE_FORGE, directory);
    }

    @ParameterizedTest(name = "Forge 1.20.1 promoted for NeoForge {0}")
    @ValueSource(strings = {"1.21.1", "26.4.1"})
    @DisplayName("A Forge mod promoted for NeoForge has its inline forge dependency pointed at neoforge on every path")
    void promotedForgeShapeOnEveryPath(String target, @TempDir Path directory) throws Exception {
        McReflect.setForceNeoForge(true);
        Map<String, String> tomls = assertEveryPathRelaxes(target, ForgeTomlChoice.FORGE_TOML, INLINE_FORGE, directory);

        for (Map.Entry<String, String> toml : tomls.entrySet()) {
            // The metadata-only batch step is for jars already built for the host's loader, so it never promotes,
            // and the CLI and AOT promote only the outer jar's toml, in the table form as well.
            if (toml.getKey().startsWith(METADATA_PATCH) || toml.getKey().matches("(CLI|AOT) nested")) continue;
            List<String> ids = ModsTomlEntries.inlineDependencies(toml.getValue()).stream()
                    .map(entry -> entry.get("modId")).toList();
            assertTrue(ids.contains("neoforge") && !ids.contains("forge"), toml.getKey() + ": " + toml.getValue());
        }
    }

    /** A Forge mods.toml in the inline form, over several lines, with Forge's mandatory keys. */
    private static final String INLINE_FORGE = """
            modLoader="javafml"
            loaderVersion="[47,)"
            license="MIT"
            mods = [
                { modId = "inlineforge", version = "1.0" },
            ]
            [dependencies]
            inlineforge = [
                { modId = "minecraft", mandatory = true, versionRange = "[1.20.1,1.21)" },
                { modId = "forge", mandatory = true, versionRange = "[47,)" },
                { modId = "geckolib", mandatory = true, versionRange = "[4.2,4.3)" },
                { modId = "embeddium", type = "incompatible", versionRange = "[,0.3.20)" },
            ]
            """;

    /** Runs every path on the toml with a copy of itself nested inside; returns each output toml by path name. */
    private Map<String, String> assertEveryPathRelaxes(String target, String entry, String toml, Path directory)
            throws Exception {
        cliTarget.set(null, target);
        RetromodVersion.TARGET_MC_VERSION = target;
        byte[] nested = jar(Map.of(entry, bytes(toml)));
        Path input = Files.write(directory.resolve("inline-fixture.jar"),
                jar(Map.of(entry, bytes(toml), NESTED, nested)));

        Map<String, Map<String, byte[]>> outputs = new LinkedHashMap<>();
        outputs.put("CLI", cli(input, directory));
        outputs.put(METADATA_PATCH, metadataPatch(input, directory));
        outputs.put("AOT", aot(input, directory, target));
        outputs.put("runtime", read(new ForgeModTransformer(target)
                .transformMod(input, Files.createDirectories(directory.resolve("runtime")))));
        outputs.put("in-place", read(new ForgeModTransformer(target).translateOrThrow(input,
                Files.createDirectories(directory.resolve("in-place")), SyntheticLibraries.NONE)));

        Map<String, String> tomls = new LinkedHashMap<>();
        for (Map.Entry<String, Map<String, byte[]>> output : outputs.entrySet()) {
            tomls.put(output.getKey(), toml(output.getValue(), output.getKey()));
            // The metadata-only step rewrites the jar's own metadata, never a bundled jar's.
            if (output.getKey().equals(METADATA_PATCH)) continue;
            byte[] nestedOutput = output.getValue().get(NESTED);
            assertNotNull(nestedOutput, output.getKey() + " kept the nested jar");
            tomls.put(output.getKey() + " nested",
                    toml(read(Files.write(Files.createTempFile(directory, "nested-", ".jar"), nestedOutput)),
                            output.getKey() + " nested"));
        }
        for (Map.Entry<String, String> output : tomls.entrySet()) {
            assertRelaxed(output.getValue(), target, output.getKey() + " on " + target);
        }
        return tomls;
    }

    /** Minecraft opens above the host, every other library is optional with no range, an incompatible entry keeps its own. */
    private static void assertRelaxed(String toml, String target, String path) {
        List<ModsTomlEntries.Entry> dependencies = ModsTomlEntries.inlineDependencies(toml);
        assertFalse(dependencies.isEmpty(), path + " kept the inline dependencies: " + toml);
        for (ModsTomlEntries.Entry dependency : dependencies) {
            String modId = dependency.get("modId");
            String range = dependency.get("versionRange");
            if ("incompatible".equals(dependency.get("type"))) {
                assertEquals("[,0.3.20)", range, path + ": " + toml);
            } else if ("minecraft".equals(modId)) {
                Matcher open = OPEN_RANGE.matcher(range);
                assertTrue(open.matches() && RetromodVersion.compareMcVersions(open.group(1), target) <= 0,
                        path + " opens Minecraft above " + target + ": " + toml);
            } else if (!"forge".equals(modId) && !"neoforge".equals(modId)) {
                assertEquals("[0,)", range, path + ": " + toml);
                assertEquals("optional", dependency.get("type"), path + " makes " + modId + " optional: " + toml);
                String mandatory = dependency.get("mandatory");
                assertTrue(mandatory == null || mandatory.equals("false"), path + ": " + toml);
            }
        }
    }

    private static String toml(Map<String, byte[]> jar, String path) {
        byte[] neoForge = jar.get(ForgeTomlChoice.NEOFORGE_TOML);
        byte[] forge = jar.get(ForgeTomlChoice.FORGE_TOML);
        assertTrue(neoForge != null || forge != null, path + " kept a mods toml: " + jar.keySet());
        return new String(neoForge != null ? neoForge : forge, StandardCharsets.UTF_8);
    }

    private Map<String, byte[]> cli(Path input, Path directory) throws Exception {
        Path output = directory.resolve("cli-output.jar");
        ModVersionInfo info = new ModVersionDetector().detectVersion(input);
        assertNotNull(info, "the CLI reads this jar's metadata");
        Method transform = RetromodCli.class.getDeclaredMethod("transformJar", Path.class,
                Path.class, RetromodTransformer.class, ModVersionInfo.class);
        transform.setAccessible(true);
        transform.invoke(null, input, output, transformer, info);
        return read(output);
    }

    /** The batch step that patches only the metadata of a jar it found already current. */
    private static Map<String, byte[]> metadataPatch(Path input, Path directory) throws Exception {
        Path copy = Files.copy(input, directory.resolve("metadata-patch.jar"));
        Method patch = RetromodCli.class.getDeclaredMethod("patchModMetadata", Path.class);
        patch.setAccessible(true);
        patch.invoke(null, copy);
        return read(copy);
    }

    private static Map<String, byte[]> aot(Path input, Path directory, String target) throws Exception {
        Path output = directory.resolve("aot-output.jar");
        ModVersionInfo info = new ModVersionDetector().detectVersion(input);
        assertNotNull(info, "AOT reads this jar's metadata");
        AotCompiler compiler = new AotCompiler(new ShimRegistry(), target);
        Method compile = AotCompiler.class.getDeclaredMethod("compileJar", Path.class, Path.class,
                ModVersionInfo.class);
        compile.setAccessible(true);
        compile.invoke(compiler, input, output, info);
        return read(output);
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] jar(Map<String, byte[]> entries) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (JarOutputStream jar = new JarOutputStream(out)) {
            for (Map.Entry<String, byte[]> entry : new TreeMap<>(entries).entrySet()) {
                jar.putNextEntry(new JarEntry(entry.getKey()));
                jar.write(entry.getValue());
                jar.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private static Map<String, byte[]> read(Path jar) throws Exception {
        assertNotNull(jar, "the path produced a jar");
        Map<String, byte[]> entries = new TreeMap<>();
        try (JarFile file = new JarFile(jar.toFile())) {
            var all = file.entries();
            while (all.hasMoreElements()) {
                JarEntry entry = all.nextElement();
                if (entry.isDirectory()) continue;
                try (var input = file.getInputStream(entry)) {
                    entries.put(entry.getName(), input.readAllBytes());
                }
            }
        }
        return entries;
    }
}
