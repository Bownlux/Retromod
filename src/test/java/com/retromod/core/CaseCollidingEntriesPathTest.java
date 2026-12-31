/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** Every runtime path keeps classes whose names differ only in letter case, as Inventory Profiles Next ships them. */
class CaseCollidingEntriesPathTest {

    private static final String OLD_TYPE = "test/casefold/OldType";
    private static final String NEW_TYPE = "test/casefold/NewType";
    private static final String SYNTHETIC = "com/retromod/generated/casefold/Helper";
    // Two classes that one file holds on macOS and Windows, and two that share a folder there.
    private static final List<String> CLASSES = List.of(
            "casefold/a/M", "casefold/a/m", "casefold/B/X", "casefold/b/Y");
    private static final String FABRIC_NESTED = "META-INF/jars/casefold-lib.jar";
    private static final String FORGE_NESTED = "META-INF/jarjar/casefold-lib.jar";

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private String savedTarget;

    @TempDir
    Path tmp;

    @BeforeEach
    void registerFixtureNames() {
        savedTarget = RetromodVersion.TARGET_MC_VERSION;
        transformer.clearRedirectsForTesting();
        transformer.registerClassRedirect(OLD_TYPE, NEW_TYPE);
        transformer.registerSyntheticClass(SYNTHETIC, emptyClass(SYNTHETIC));
    }

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        transformer.clearRedirectsForTesting();
        transformer.clearJarClassBytesProvider();
    }

    @ParameterizedTest(name = "{0} on {1}")
    @CsvSource({"Fabric runtime,1.21.1", "Fabric runtime,26.4", "Quilt runtime,26.4", "Forge runtime,1.21.1",
            "Forge runtime,26.4"})
    @DisplayName("A mod jar keeps both spellings of each class, each translated")
    void outerJar(String path, String target) throws Exception {
        String jarName = "casefold-outer.jar";
        Map<String, byte[]> mod = new LinkedHashMap<>();
        mod.put(metadataName(path), bytes(metadata(path, "casefold_outer", null)));
        CLASSES.forEach(name -> mod.put(name + ".class", fixtureClass(name)));

        Map<String, byte[]> output = run(path, target, jar(mod, jarName));

        assertTranslated(output, SyntheticEmbedder.embeddedBase(jarName), path);
    }

    // 1.21.1 runs Fabric's processNestedJiJJar; 26.4 runs remapNestedJar.
    @ParameterizedTest(name = "{0} on {1}")
    @CsvSource({"Fabric runtime,1.21.1", "Fabric runtime,26.4", "Forge runtime,1.21.1", "Forge runtime,26.4"})
    @DisplayName("A bundled jar keeps both spellings of each class, each translated")
    void nestedJar(String path, String target) throws Exception {
        String jarName = "casefold-host.jar";
        String nestedEntry = path.startsWith("Forge") ? FORGE_NESTED : FABRIC_NESTED;
        Map<String, byte[]> library = new LinkedHashMap<>();
        library.put(metadataName(path), bytes(metadata(path, "casefold_lib", null)));
        CLASSES.forEach(name -> library.put(name + ".class", fixtureClass(name)));
        Map<String, byte[]> mod = new LinkedHashMap<>();
        mod.put(metadataName(path), bytes(metadata(path, "casefold_host", nestedEntry)));
        mod.put("host/Main.class", emptyClass("host/Main"));
        mod.put(nestedEntry, jarBytes(library));

        Map<String, byte[]> output = run(path, target, jar(mod, jarName));

        byte[] nested = output.get(nestedEntry);
        assertNotNull(nested, path + " kept the bundled jar");
        assertTranslated(read(nested), SyntheticEmbedder.embeddedBase(jarName + "!/" + nestedEntry), path);
    }

    // A case-sensitive disk (CI) keeps both spellings even without the fix, so this checks what reaches the disk.
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"Fabric", "Fabric nested", "Forge", "Forge nested", "Quilt"})
    @DisplayName("Each extractor writes one spelling to disk and keeps the other in memory")
    void extractorKeepsSecondSpellingOffDisk(String extractor) throws Exception {
        Map<String, byte[]> mod = new LinkedHashMap<>();
        CLASSES.forEach(name -> mod.put(name + ".class", fixtureClass(name)));
        Path input = jar(mod, "casefold-extract.jar");
        Path dir = Files.createDirectories(tmp.resolve("extract-" + extractor.replace(' ', '-')));

        Map<String, byte[]> held = switch (extractor) {
            case "Fabric" -> new FabricModTransformer("26.4").extractJar(input, dir);
            case "Fabric nested" -> new FabricModTransformer("26.4").extractJar(input, dir,
                    RetromodTransformer.NestedArchiveBudget.defaults());
            case "Forge" -> new ForgeModTransformer("26.4").extractJar(input, dir);
            case "Forge nested" -> new ForgeModTransformer("26.4").extractNestedJar(input, dir,
                    RetromodTransformer.NestedArchiveBudget.defaults(), "casefold-extract.jar");
            case "Quilt" -> new QuiltModTransformer("26.4").unpack(input, dir, new ArrayList<>());
            default -> throw new IllegalArgumentException(extractor);
        };

        assertEquals(List.of("casefold/a/m.class", "casefold/b/Y.class"), List.copyOf(held.keySet()),
                extractor + " kept these entries in memory");
        assertEquals(List.of("M.class"), fileNames(dir.resolve("casefold/a")),
                extractor + " wrote only the first spelling of casefold/a/M");
        assertEquals(List.of("B", "a"), fileNames(dir.resolve("casefold")),
                extractor + " wrote only the first spelling of the casefold/B folder");
    }

    private static List<String> fileNames(Path dir) throws IOException {
        try (var files = Files.list(dir)) {
            return files.map(file -> file.getFileName().toString()).sorted().toList();
        }
    }

    /** Each class is present under its own name, holds its own bytes, and took the redirect and the helper move. */
    private static void assertTranslated(Map<String, byte[]> jar, String embeddedBase, String path) {
        for (String name : CLASSES) {
            byte[] bytes = jar.get(name + ".class");
            assertNotNull(bytes, path + " lost " + name + ".class; the jar holds " + jar.keySet());
            ClassNode node = new ClassNode();
            new ClassReader(bytes).accept(node, 0);
            assertEquals(name, node.name, path + " wrote another class's bytes under " + name + ".class");
            assertEquals("L" + NEW_TYPE + ";", field(node, "redirected").desc, path + " left " + name + " untranslated");
            assertEquals("L" + embeddedBase + SYNTHETIC + ";", field(node, "helper").desc,
                    path + " left " + name + " naming the shared helper");
        }
        assertNotNull(jar.get(embeddedBase + SYNTHETIC + ".class"), path + " embedded the helper the classes name");
    }

    private Map<String, byte[]> run(String path, String target, Path input) throws Exception {
        RetromodVersion.TARGET_MC_VERSION = target;
        Path outputDir = Files.createDirectories(tmp.resolve(path.replace(' ', '-') + "-" + target));
        Path output = switch (path) {
            case "Fabric runtime" -> new FabricModTransformer(target).transformMod(input, outputDir);
            case "Quilt runtime" -> new QuiltModTransformer(target).transformMod(input, outputDir);
            case "Forge runtime" -> new ForgeModTransformer(target).transformMod(input, outputDir);
            default -> throw new IllegalArgumentException(path);
        };
        assertNotNull(output, path + " produced a jar");
        return read(Files.readAllBytes(output));
    }

    private static String metadataName(String path) {
        return switch (path) {
            case "Quilt runtime" -> "quilt.mod.json";
            case "Forge runtime" -> "META-INF/mods.toml";
            default -> "fabric.mod.json";
        };
    }

    private static String metadata(String path, String id, String nestedJar) {
        return switch (path) {
            case "Quilt runtime" -> "{\"schema_version\":1,\"quilt_loader\":{\"group\":\"fixture\",\"id\":\"" + id
                    + "\",\"version\":\"1.0\",\"depends\":[{\"id\":\"minecraft\",\"versions\":\"~1.20.1\"}]}}";
            case "Forge runtime" -> "modLoader=\"javafml\"\nloaderVersion=\"[47,)\"\nlicense=\"MIT\"\n[[mods]]\nmodId=\""
                    + id + "\"\nversion=\"1.0.0\"\n[[dependencies." + id + "]]\nmodId=\"minecraft\"\nmandatory=true\n"
                    + "versionRange=\"[1.20.1,1.21)\"\nordering=\"NONE\"\nside=\"BOTH\"\n";
            default -> "{\"schemaVersion\":1,\"id\":\"" + id + "\",\"version\":\"1.0.0\","
                    + "\"depends\":{\"minecraft\":\"~1.20.1\"}"
                    + (nestedJar == null ? "" : ",\"jars\":[{\"file\":\"" + nestedJar + "\"}]") + "}";
        };
    }

    private static FieldNode field(ClassNode node, String name) {
        return node.fields.stream().filter(field -> field.name.equals(name)).findFirst()
                .orElseThrow(() -> new AssertionError(node.name + " has no field " + name));
    }

    /** A class that names a type the transform redirects and a helper it embeds per mod. */
    private static byte[] fixtureClass(String name) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, name, null, "java/lang/Object", null);
        writer.visitField(Opcodes.ACC_PRIVATE, "redirected", "L" + OLD_TYPE + ";", null, null).visitEnd();
        writer.visitField(Opcodes.ACC_PRIVATE, "helper", "L" + SYNTHETIC + ";", null, null).visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] emptyClass(String name) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, name, null, "java/lang/Object", null);
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] jarBytes(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (JarOutputStream jar = new JarOutputStream(out)) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                jar.putNextEntry(new JarEntry(entry.getKey()));
                jar.write(entry.getValue());
                jar.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private Path jar(Map<String, byte[]> entries, String name) throws IOException {
        return Files.write(tmp.resolve(name), jarBytes(entries));
    }

    // Read as a stream, so two names that differ only in case come back as two entries.
    private static Map<String, byte[]> read(byte[] jar) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(jar))) {
            for (ZipEntry entry; (entry = in.getNextEntry()) != null; ) {
                if (!entry.isDirectory()) entries.put(entry.getName(), in.readAllBytes());
            }
        }
        return entries;
    }
}
