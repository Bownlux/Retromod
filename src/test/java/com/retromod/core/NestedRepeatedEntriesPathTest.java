/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import com.google.gson.JsonParser;
import com.retromod.aot.AotCompiler;
import com.retromod.cli.RetromodCli;
import com.retromod.embedder.ModVersionInfo;
import com.retromod.shim.ShimRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Every nested-jar loop translates a mod whose bundled jar lists an entry twice, as SkyBlocker's Dandelion does. */
class NestedRepeatedEntriesPathTest {

    private static final String FABRIC_NESTED = "META-INF/jars/dandelion.jar";
    private static final String FORGE_NESTED = "META-INF/jarjar/library.jar";

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private Field cliTarget;
    private String savedCliTarget;
    private String savedTarget;

    @TempDir
    Path tmp;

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
        transformer.clearRedirectsForTesting();
        transformer.clearJarClassBytesProvider();
    }

    // 1.21.1 runs Fabric's processNestedJiJJar; 26.4 runs remapNestedJar, which takes the nested jars over on 26.x hosts.
    @ParameterizedTest(name = "{0} on {1}")
    @CsvSource({"CLI,1.21.1", "AOT,1.21.1", "Fabric runtime,1.21.1", "CLI,26.4", "AOT,26.4", "Fabric runtime,26.4"})
    @DisplayName("A Fabric mod bundling Dandelion's shape keeps Dandelion's own fabric.mod.json, listed once")
    void fabricPaths(String path, String target) throws Exception {
        Map<String, byte[]> outer = new LinkedHashMap<>();
        outer.put("fabric.mod.json", bytes("{\"schemaVersion\":1,\"id\":\"outer\",\"version\":\"1.0.0\","
                + "\"depends\":{\"minecraft\":\"~1.20.1\"},\"jars\":[{\"file\":\"" + FABRIC_NESTED + "\"}]}"));
        outer.put("outer/Main.class", plainClass("outer/Main"));
        outer.put(FABRIC_NESTED, dandelionShape());

        Map<String, byte[]> output = run(path, target, jar(outer, "fabric-outer.jar"));

        byte[] nested = output.get(FABRIC_NESTED);
        assertNotNull(nested, path + " kept the bundled jar");
        assertEachNameOnce(nested, path);
        String id = JsonParser.parseString(new String(streamedFirst(nested, "fabric.mod.json"), StandardCharsets.UTF_8))
                .getAsJsonObject().get("id").getAsString();
        assertEquals("dandelion", id, path + " keeps the copy Fabric Loader reads, not LibNinePatch's");
    }

    @ParameterizedTest(name = "{0} on {1}")
    @CsvSource({"CLI,1.21.1", "AOT,1.21.1", "Forge runtime,1.21.1"})
    @DisplayName("A Forge mod bundling a jar that lists its mods.toml twice keeps one copy of it")
    void forgePaths(String path, String target) throws Exception {
        Map<String, byte[]> outer = new LinkedHashMap<>();
        outer.put("META-INF/mods.toml", bytes(forgeToml("outer")));
        outer.put("outer/Main.class", plainClass("outer/Main"));
        outer.put(FORGE_NESTED, forgeLibraryShape());

        Map<String, byte[]> output = run(path, target, jar(outer, "forge-outer.jar"));

        byte[] nested = output.get(FORGE_NESTED);
        assertNotNull(nested, path + " kept the bundled jar");
        assertEachNameOnce(nested, path);
        assertTrue(new String(streamedFirst(nested, "META-INF/mods.toml"), StandardCharsets.UTF_8)
                .contains("modId=\"library\""), path + " keeps the library's own mods.toml");
    }

    /** Dandelion's own metadata listed twice, LibNinePatch's merged in, and two licenses. */
    private static byte[] dandelionShape() {
        RepeatedEntryZip zip = new RepeatedEntryZip();
        int own = zip.local("fabric.mod.json", bytes("{\"schemaVersion\":1,\"id\":\"dandelion\",\"version\":\"1.0.0\","
                + "\"depends\":{\"minecraft\":\"~1.20.1\"}}"));
        zip.local("dandelion/Api.class", plainClass("dandelion/Api"));
        zip.local("fabric.mod.json", bytes("{\"schemaVersion\":1,\"id\":\"libninepatch\",\"version\":\"1.0.0\"}"));
        zip.local("LICENSE", bytes("MPL"));
        zip.local("LICENSE", bytes("LGPL"));
        zip.repeatRecord(own);
        return zip.bytes();
    }

    /** A Forge library whose mods.toml record is listed twice. */
    private static byte[] forgeLibraryShape() {
        RepeatedEntryZip zip = new RepeatedEntryZip();
        int own = zip.local("META-INF/mods.toml", bytes(forgeToml("library")));
        zip.local("library/Api.class", plainClass("library/Api"));
        zip.local("LICENSE", bytes("MIT"));
        zip.repeatRecord(own);
        return zip.bytes();
    }

    private Map<String, byte[]> run(String path, String target, Path input) throws Exception {
        cliTarget.set(null, target);
        RetromodVersion.TARGET_MC_VERSION = target;
        Path output = tmp.resolve(path.replace(' ', '-') + "-" + input.getFileName());
        switch (path) {
            case "CLI" -> {
                Method transform = RetromodCli.class.getDeclaredMethod("transformJar", Path.class, Path.class,
                        RetromodTransformer.class, ModVersionInfo.class);
                transform.setAccessible(true);
                invoke(transform, null, input, output, transformer, info(input));
            }
            case "AOT" -> {
                Method compile = AotCompiler.class.getDeclaredMethod("compileJar", Path.class, Path.class,
                        ModVersionInfo.class);
                compile.setAccessible(true);
                invoke(compile, new AotCompiler(new ShimRegistry(), target), input, output, info(input));
            }
            case "Fabric runtime" -> output = new FabricModTransformer(target)
                    .transformMod(input, Files.createDirectories(tmp.resolve("fabric-out")));
            case "Forge runtime" -> output = new ForgeModTransformer(target)
                    .transformMod(input, Files.createDirectories(tmp.resolve("forge-out")));
            default -> throw new IllegalArgumentException(path);
        }
        assertNotNull(output, path + " produced a jar");
        return read(output);
    }

    private static ModVersionInfo info(Path input) throws IOException {
        ModVersionInfo info = new ModVersionDetector().detectVersion(input);
        assertNotNull(info, "the jar's metadata is readable");
        return info;
    }

    private static void invoke(Method method, Object target, Object... args) throws Exception {
        try {
            method.invoke(target, args);
        } catch (InvocationTargetException failure) {
            if (failure.getCause() instanceof Exception cause) throw cause;
            throw failure;
        }
    }

    private static void assertEachNameOnce(byte[] jar, String path) throws IOException {
        List<String> names = new ArrayList<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(jar))) {
            for (ZipEntry entry; (entry = in.getNextEntry()) != null; ) names.add(entry.getName());
        }
        Set<String> seen = new HashSet<>();
        for (String name : names) {
            assertTrue(seen.add(name), path + " left " + name + " twice in the bundled jar: " + names);
        }
    }

    private static byte[] streamedFirst(byte[] jar, String name) throws IOException {
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(jar))) {
            for (ZipEntry entry; (entry = in.getNextEntry()) != null; ) {
                if (entry.getName().equals(name)) return in.readAllBytes();
            }
        }
        throw new AssertionError(name + " is missing from the bundled jar");
    }

    private static String forgeToml(String modId) {
        return "modLoader=\"javafml\"\nloaderVersion=\"[47,)\"\nlicense=\"MIT\"\n[[mods]]\nmodId=\"" + modId
                + "\"\nversion=\"1.0.0\"\n[[dependencies." + modId + "]]\nmodId=\"minecraft\"\nmandatory=true\n"
                + "versionRange=\"[1.20.1,1.21)\"\nordering=\"NONE\"\nside=\"BOTH\"\n";
    }

    private static byte[] plainClass(String name) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private Path jar(Map<String, byte[]> entries, String name) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (JarOutputStream jar = new JarOutputStream(out)) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                jar.putNextEntry(new JarEntry(entry.getKey()));
                jar.write(entry.getValue());
                jar.closeEntry();
            }
        }
        return Files.write(tmp.resolve(name), out.toByteArray());
    }

    private static Map<String, byte[]> read(Path jar) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (JarFile file = new JarFile(jar.toFile())) {
            for (JarEntry entry : java.util.Collections.list(file.entries())) {
                if (entry.isDirectory()) continue;
                try (var input = file.getInputStream(entry)) {
                    entries.put(entry.getName(), input.readAllBytes());
                }
            }
        }
        return entries;
    }
}
