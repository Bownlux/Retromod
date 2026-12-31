/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import com.retromod.cli.RetromodCli;
import com.retromod.embedder.ModVersionInfo;
import com.retromod.util.McReflect;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/** The CLI and AOT unseal Holder for architectury's RegistrySupplier and kirin's ForwardingHolder, as the Fabric runtime path does. */
class SealedSupertypeCliPathTest {

    private static final String TARGET = "26.4.1";
    private static final String HOLDER = "net/minecraft/core/Holder";
    private static final String NESTED = "META-INF/jars/kirin.jar";
    private static final String ENTRY = "extendable\tclass\t" + HOLDER;

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private Field cliTarget;
    private String savedCliTarget;
    private String savedTarget;
    private ClassLoader savedHost;
    private Field gameJarIndex;
    private Object savedIndex;

    @TempDir
    Path tmp;

    @BeforeEach
    void saveState() throws Exception {
        cliTarget = RetromodCli.class.getDeclaredField("TARGET_MC_VERSION");
        cliTarget.setAccessible(true);
        savedCliTarget = (String) cliTarget.get(null);
        savedTarget = RetromodVersion.TARGET_MC_VERSION;
        savedHost = ClassResourceInspector.offlineHost();
        gameJarIndex = RetromodTransformer.class.getDeclaredField("fuzzyResolver");
        gameJarIndex.setAccessible(true);
        savedIndex = gameJarIndex.get(transformer);
        transformer.clearRedirectsForTesting();
        McReflect.setForceForge(false);
        McReflect.setForceNeoForge(false);
        cliTarget.set(null, TARGET);
        RetromodVersion.TARGET_MC_VERSION = TARGET;
        byte[] holder = holder(true);
        // 26.4.1's Holder, as --host-jar serves it.
        ClassResourceInspector.setOfflineHost(new ClassLoader(null) {
            @Override
            public InputStream getResourceAsStream(String resource) {
                return resource.equals(HOLDER + ".class") ? new ByteArrayInputStream(holder) : null;
            }
        });
    }

    @AfterEach
    void restoreState() throws Exception {
        ClassResourceInspector.setOfflineHost(savedHost);
        gameJarIndex.set(transformer, savedIndex);
        cliTarget.set(null, savedCliTarget);
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        transformer.setModSourceVersion(null);
        transformer.clearRedirectsForTesting();
        transformer.clearJarClassBytesProvider();
    }

    @Test
    @DisplayName("CLI: the outer jar gets its own widener and the bundled jar's official widener gains the entry")
    void cliUnsealsBothJars() throws Exception {
        Map<String, byte[]> outer = cliTransform(mod());

        assertEquals("accessWidener\tv2\tofficial\n" + ENTRY + "\n", text(outer, SealedSupertypeUnsealer.CREATED_WIDENER));
        assertTrue(text(outer, "fabric.mod.json").contains("\"accessWidener\": \"" + SealedSupertypeUnsealer.CREATED_WIDENER + "\""),
                "fabric.mod.json names the new widener");
        Map<String, byte[]> nested = read(outer.get(NESTED));
        assertTrue(text(nested, "kirin.accesswidener").contains(ENTRY), text(nested, "kirin.accesswidener"));
    }

    @Test
    @DisplayName("CLI with only a vanilla --mc-jar: the index of that jar says Holder is sealed, so both jars still get the entry")
    void cliReadsTheGameJarWithoutHostJars() throws Exception {
        useOnlyTheGameJar(true);
        assertBothJarsUnsealed(cliTransform(mod()));
    }

    @Test
    @DisplayName("CLI with a game jar whose Holder is not sealed: neither jar gets a widener entry")
    void cliLeavesAnUnsealedHolderAlone() throws Exception {
        useOnlyTheGameJar(false);
        Map<String, byte[]> outer = cliTransform(mod());

        assertFalse(outer.containsKey(SealedSupertypeUnsealer.CREATED_WIDENER), "no widener is added to the outer jar: " + outer.keySet());
        assertFalse(text(outer, "fabric.mod.json").contains(SealedSupertypeUnsealer.CREATED_WIDENER), "fabric.mod.json names no new widener");
        Map<String, byte[]> nested = read(outer.get(NESTED));
        assertFalse(text(nested, "kirin.accesswidener").contains(ENTRY), "the bundled jar's widener: " + text(nested, "kirin.accesswidener"));
    }

    @Test
    @DisplayName("AOT: the outer jar gets its own widener and the bundled jar's official widener gains the entry")
    void aotUnsealsBothJars() throws Exception {
        assertBothJarsUnsealed(aotCompile(mod()));
    }

    @Test
    @DisplayName("AOT with only the indexed game jar unseals both jars too")
    void aotReadsTheGameJarWithoutHostJars() throws Exception {
        useOnlyTheGameJar(true);
        assertBothJarsUnsealed(aotCompile(mod()));
    }

    private static void assertBothJarsUnsealed(Map<String, byte[]> outer) throws IOException {
        assertEquals("accessWidener\tv2\tofficial\n" + ENTRY + "\n", text(outer, SealedSupertypeUnsealer.CREATED_WIDENER),
                "the outer jar's own widener");
        assertTrue(text(outer, "fabric.mod.json").contains("\"accessWidener\": \"" + SealedSupertypeUnsealer.CREATED_WIDENER + "\""),
                "fabric.mod.json names the new widener");
        Map<String, byte[]> nested = read(outer.get(NESTED));
        assertTrue(text(nested, "kirin.accesswidener").contains(ENTRY), "the bundled jar's widener: " + text(nested, "kirin.accesswidener"));
    }

    // No --host-jar and no patched NeoForge layout: only the --mc-jar the CLI indexed, a vanilla 26.4.1 client, knows Holder.
    private void useOnlyTheGameJar(boolean sealed) throws Exception {
        ClassResourceInspector.setOfflineHost(null);
        assertNull(ClassResourceInspector.read(HOLDER), "nothing but the game jar index may answer for Holder here");
        Path client = tmp.resolve("client-26.4.1.jar");
        Files.write(client, jarBytes(Map.of(HOLDER + ".class", holder(sealed))));
        FuzzyMethodResolver index = new FuzzyMethodResolver();
        index.indexJar(client);
        assertTrue(index.hasClass(HOLDER), "the index read the jar");
        assertEquals(sealed, index.isSealed(HOLDER), "the index keeps whether the jar's Holder is sealed");
        gameJarIndex.set(transformer, index);
    }

    /** Runs AOT on one jar as batch --aot does, with its own cache, and reads the jar it wrote. */
    private Map<String, byte[]> aotCompile(Path input) throws Exception {
        Method offline = com.retromod.aot.AotCompiler.class.getDeclaredMethod("forOfflineInputs", com.retromod.shim.ShimRegistry.class,
                String.class, Path.class);
        offline.setAccessible(true);
        com.retromod.aot.AotCompiler compiler = (com.retromod.aot.AotCompiler) offline.invoke(null, new com.retromod.shim.ShimRegistry(),
                TARGET, tmp.toRealPath().resolve("aot-cache"));
        Path output = compiler.compileModAot(input, true);
        assertNotEquals(input, output, "AOT wrote a translated jar");
        return read(Files.readAllBytes(output));
    }

    /** Runs the CLI's translation of one jar as the batch does, and reads the jar it wrote. */
    private Map<String, byte[]> cliTransform(Path input) throws Exception {
        Path output = tmp.resolve("cli-out.jar");
        ModVersionInfo info = new ModVersionDetector().detectVersion(input);
        assertNotNull(info, "the jar's metadata is readable");
        transformer.setModSourceVersion(info.targetMcVersion());
        Method transform = RetromodCli.class.getDeclaredMethod("transformJar", Path.class, Path.class,
                RetromodTransformer.class, ModVersionInfo.class);
        transform.setAccessible(true);
        try {
            transform.invoke(null, input, output, transformer, info);
        } catch (InvocationTargetException failure) {
            if (failure.getCause() instanceof Exception cause) throw cause;
            throw failure;
        }
        return read(Files.readAllBytes(output));
    }

    /** A 26.1 Fabric mod whose supplier implements Holder, bundling a library whose holder does the same. */
    private Path mod() throws IOException {
        Map<String, byte[]> library = new LinkedHashMap<>();
        library.put("fabric.mod.json", json("{\"schemaVersion\":1,\"id\":\"kirin\",\"version\":\"1.0.0\","
                + "\"accessWidener\":\"kirin.accesswidener\",\"depends\":{\"minecraft\":\"~26.1\"}}"));
        library.put("kirin.accesswidener", json("accessWidener\tv2\tofficial\n"));
        library.put("com/minelittlepony/common/util/registry/ForwardingHolder.class",
                holderType("com/minelittlepony/common/util/registry/ForwardingHolder"));
        Map<String, byte[]> outer = new LinkedHashMap<>();
        outer.put("fabric.mod.json", json("{\"schemaVersion\":1,\"id\":\"architectury\",\"version\":\"1.0.0\","
                + "\"depends\":{\"minecraft\":\"~26.1\"},\"jars\":[{\"file\":\"" + NESTED + "\"}]}"));
        outer.put("dev/architectury/registry/registries/RegistrySupplier.class",
                holderType("dev/architectury/registry/registries/RegistrySupplier"));
        outer.put(NESTED, jarBytes(library));
        return Files.write(tmp.resolve("architectury-1.0.0.jar"), jarBytes(outer));
    }

    /** Holder as 26.4.1 ships it, sealed to its two kinds, or as 26.1 did, open to any implementation. */
    private static byte[] holder(boolean sealed) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT, HOLDER, null, "java/lang/Object", null);
        if (sealed) {
            writer.visitPermittedSubclass(HOLDER + "$Direct");
            writer.visitPermittedSubclass(HOLDER + "$Reference");
        }
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] holderType(String name) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT, name, null, "java/lang/Object",
                new String[]{HOLDER});
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] json(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static String text(Map<String, byte[]> entries, String name) {
        assertNotNull(entries.get(name), name + " is in the jar: " + entries.keySet());
        return new String(entries.get(name), StandardCharsets.UTF_8);
    }

    private static byte[] jarBytes(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream jar = new ZipOutputStream(out)) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                jar.putNextEntry(new ZipEntry(entry.getKey()));
                jar.write(entry.getValue());
                jar.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private static Map<String, byte[]> read(byte[] jar) throws IOException {
        assertNotNull(jar, "the bundled jar is still there");
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(jar))) {
            for (ZipEntry entry; (entry = in.getNextEntry()) != null; ) {
                if (!entry.isDirectory()) entries.putIfAbsent(entry.getName(), in.readAllBytes());
            }
        }
        return entries;
    }
}
