/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/**
 * Porting Lib's {@code DeferredHolder} implements {@code Holder}, which 26.2 sealed to its own
 * {@code Direct} and {@code Reference}. On 26.3 the class failed to load, so Sophisticated
 * Backpacks, which worked on 26.1.2, lost its entrypoint and every recipe naming its items.
 */
class SealedSupertypeUnsealerTest {

    private static final String HOLDER = "net/minecraft/core/Holder";

    /** A host whose Holder permits only its own two classes. */
    private static final Function<String, ClassNode> SEALED_HOST = name -> {
        if (!name.equals(HOLDER)) return null;
        ClassNode holder = new ClassNode();
        holder.name = HOLDER;
        holder.permittedSubclasses = List.of(HOLDER + "$Direct", HOLDER + "$Reference");
        return holder;
    };

    @Test
    @DisplayName("a jar without a widener gets one that unseals Holder, named in fabric.mod.json")
    void createsWidener(@TempDir Path jar) throws Exception {
        writeMod(jar, "{\"schemaVersion\":1,\"id\":\"porting_lib_lazy_registration\"}");
        writeClass(jar, "io/example/DeferredHolder", HOLDER);

        assertEquals(Set.of(HOLDER), SealedSupertypeUnsealer.unseal(jar, SEALED_HOST));
        assertEquals("accessWidener\tv2\tofficial\nextendable\tclass\t" + HOLDER + "\n",
                Files.readString(jar.resolve(SealedSupertypeUnsealer.CREATED_WIDENER)));
        assertTrue(Files.readString(jar.resolve("fabric.mod.json"))
                .contains("\"accessWidener\": \"" + SealedSupertypeUnsealer.CREATED_WIDENER + "\""));
    }

    @Test
    @DisplayName("an official-namespace widener the jar already has gains the entry")
    void appendsToExistingWidener(@TempDir Path jar) throws Exception {
        writeMod(jar, "{\"schemaVersion\":1,\"id\":\"lib\",\"accessWidener\":\"lib.accesswidener\"}");
        Files.writeString(jar.resolve("lib.accesswidener"), "accessWidener\tv2\tofficial\naccessible\tclass\tnet/minecraft/Foo\n");
        writeClass(jar, "io/example/DeferredHolder", HOLDER);

        SealedSupertypeUnsealer.unseal(jar, SEALED_HOST);
        assertEquals("accessWidener\tv2\tofficial\naccessible\tclass\tnet/minecraft/Foo\nextendable\tclass\t" + HOLDER + "\n",
                Files.readString(jar.resolve("lib.accesswidener")));
        assertFalse(Files.exists(jar.resolve(SealedSupertypeUnsealer.CREATED_WIDENER)));
    }

    @Test
    @DisplayName("a widener still in the intermediary namespace is left alone")
    void leavesIntermediaryWidener(@TempDir Path jar) throws Exception {
        writeMod(jar, "{\"schemaVersion\":1,\"id\":\"lib\",\"accessWidener\":\"lib.accesswidener\"}");
        Files.writeString(jar.resolve("lib.accesswidener"), "accessWidener\tv2\tintermediary\n");
        writeClass(jar, "io/example/DeferredHolder", HOLDER);

        assertTrue(SealedSupertypeUnsealer.unseal(jar, SEALED_HOST).isEmpty());
        assertEquals("accessWidener\tv2\tintermediary\n", Files.readString(jar.resolve("lib.accesswidener")));
    }

    @Test
    @DisplayName("an unsealed host type, or a permitted class, needs nothing")
    void nothingToUnseal(@TempDir Path jar) throws Exception {
        writeMod(jar, "{\"schemaVersion\":1,\"id\":\"lib\"}");
        writeClass(jar, "io/example/DeferredHolder", HOLDER);
        assertTrue(SealedSupertypeUnsealer.unseal(jar, name -> null).isEmpty());

        writeClass(jar, "io/example/DeferredHolder", "java/lang/Runnable");
        assertTrue(SealedSupertypeUnsealer.unseal(jar, SEALED_HOST).isEmpty());
        assertFalse(Files.exists(jar.resolve(SealedSupertypeUnsealer.CREATED_WIDENER)));
    }

    @Test
    @DisplayName("CLI and AOT: a translated jar on disk gets the widener, and a second pass adds nothing")
    void jarOnDisk(@TempDir Path dir) throws Exception {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("fabric.mod.json", "{\"schemaVersion\":1,\"id\":\"architectury\"}".getBytes(StandardCharsets.UTF_8));
        entries.put("dev/architectury/registry/registries/RegistrySupplier.class", classBytes("dev/architectury/registry/registries/RegistrySupplier", HOLDER));
        Path jar = Files.write(dir.resolve("architectury.jar"), zip(entries));

        assertTrue(SealedSupertypeUnsealer.applyToJar(jar, "26.4.1", SEALED_HOST));
        Map<String, byte[]> out = unzip(Files.readAllBytes(jar));
        assertEquals("accessWidener\tv2\tofficial\nextendable\tclass\t" + HOLDER + "\n", text(out, SealedSupertypeUnsealer.CREATED_WIDENER));
        assertTrue(text(out, "fabric.mod.json").contains("\"accessWidener\": \"" + SealedSupertypeUnsealer.CREATED_WIDENER + "\""));
        assertTrue(out.containsKey("dev/architectury/registry/registries/RegistrySupplier.class"), "every other entry stays");

        byte[] once = Files.readAllBytes(jar);
        assertFalse(SealedSupertypeUnsealer.applyToJar(jar, "26.4.1", SEALED_HOST), "the entry is already there");
        assertArrayEquals(once, Files.readAllBytes(jar));
    }

    @Test
    @DisplayName("A nested jar's own official widener gains the entry in memory, and an intermediary host leaves jars alone")
    void nestedJar() throws Exception {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("fabric.mod.json", "{\"schemaVersion\":1,\"id\":\"kirin\",\"accessWidener\":\"kirin.aw\"}".getBytes(StandardCharsets.UTF_8));
        entries.put("kirin.aw", "accessWidener v2 official\naccessible class net/minecraft/Foo\n".getBytes(StandardCharsets.UTF_8));
        entries.put("com/minelittlepony/common/util/registry/ForwardingHolder.class",
                classBytes("com/minelittlepony/common/util/registry/ForwardingHolder", HOLDER));
        byte[] jar = zip(entries);

        Map<String, byte[]> out = unzip(SealedSupertypeUnsealer.applyToJarBytes(jar, "26.4.1", SEALED_HOST));
        assertEquals("accessWidener v2 official\naccessible class net/minecraft/Foo\nextendable\tclass\t" + HOLDER + "\n", text(out, "kirin.aw"));
        assertFalse(out.containsKey(SealedSupertypeUnsealer.CREATED_WIDENER));
        assertSame(jar, SealedSupertypeUnsealer.applyToJarBytes(jar, "1.21.1", SEALED_HOST), "an intermediary host reads no official widener");
    }

    @Test
    @DisplayName("A widener declared as ./name gains the entry in that file, and one that leaves the jar is left alone")
    void declaredPathsAreEntryNames() throws Exception {
        String json = "{\"schemaVersion\":1,\"id\":\"mod\",\"accessWidener\":\"%s\"}";
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("fabric.mod.json", String.format(json, "./x.accesswidener").getBytes(StandardCharsets.UTF_8));
        entries.put("x.accesswidener", "accessWidener v2 official\naccessible field net/minecraft/Foo bar I\n".getBytes(StandardCharsets.UTF_8));
        entries.put("mod/OwnHolder.class", classBytes("mod/OwnHolder", HOLDER));

        Map<String, byte[]> out = unzip(SealedSupertypeUnsealer.applyToJarBytes(zip(entries), "26.4.1", SEALED_HOST));
        assertEquals("accessWidener v2 official\naccessible field net/minecraft/Foo bar I\nextendable\tclass\t" + HOLDER + "\n",
                text(out, "x.accesswidener"), "the mod's own widener keeps its entries and gains the new one");
        assertEquals(String.format(json, "./x.accesswidener"), text(out, "fabric.mod.json"), "the declaration is unchanged");
        assertFalse(out.containsKey(SealedSupertypeUnsealer.CREATED_WIDENER));

        entries.put("fabric.mod.json", String.format(json, "../x.accesswidener").getBytes(StandardCharsets.UTF_8));
        byte[] outside = zip(entries);
        assertSame(outside, SealedSupertypeUnsealer.applyToJarBytes(outside, "26.4.1", SEALED_HOST), "a path outside the jar changes nothing");
        assertEquals("a/b.aw", SealedSupertypeUnsealer.entryName("/a/./c/../b.aw"));
    }

    private static void writeMod(Path jar, String json) throws Exception {
        Files.writeString(jar.resolve("fabric.mod.json"), json);
    }

    private static void writeClass(Path jar, String name, String iface) throws Exception {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(V17, ACC_PUBLIC | ACC_ABSTRACT, name, null, "java/lang/Object", new String[]{iface});
        cw.visitEnd();
        Path file = jar.resolve(name + ".class");
        Files.createDirectories(file.getParent());
        Files.write(file, cw.toByteArray());
    }

    private static byte[] classBytes(String name, String iface) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(V17, ACC_PUBLIC | ACC_ABSTRACT | ACC_INTERFACE, name, null, "java/lang/Object", new String[]{iface});
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] zip(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes)) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                out.putNextEntry(new ZipEntry(entry.getKey()));
                out.write(entry.getValue());
                out.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    private static Map<String, byte[]> unzip(byte[] jar) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(jar))) {
            for (ZipEntry entry; (entry = in.getNextEntry()) != null; ) entries.put(entry.getName(), in.readAllBytes());
        }
        return entries;
    }

    private static String text(Map<String, byte[]> entries, String name) {
        assertNotNull(entries.get(name), name + " is in the jar");
        return new String(entries.get(name), StandardCharsets.UTF_8);
    }
}
