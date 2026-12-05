/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.fabric;

import com.retromod.core.RetromodTransformer;
import com.retromod.loaderapi.CliHarness;
import com.retromod.loaderapi.LoaderApiFixtures;
import com.retromod.polyfill.fabric.MaterialPolyfill;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarFile;

import static org.junit.jupiter.api.Assertions.*;

/** A Fabric 1.17 to 1.19.4 mod's Material constants, by their intermediary ids, on a 26.x host and on a 1.20 to 1.21.11 one. */
class Fabric118MaterialNamesTest {

    private static final String MATERIAL = "net/minecraft/class_3614";
    /** CreativeCore 1.18.2's reads: ids 1.17 added, CORAL's id that 1.17 named MOSS, and one 1.16.5 constant. */
    private static final Map<String, String> IDS = Map.of(
            "field_27340", "AMETHYST", "field_27890", "POWDER_SNOW", "field_28242", "SCULK",
            "field_37828", "FROGSPAWN", "field_38977", "FROGLIGHT", "field_42857", "DECORATED_POT",
            "field_15921", "MOSS", "field_15959", "AIR");

    @TempDir
    Path dir;

    @AfterEach
    void reset() {
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("On 26.3 each constant reads the rebuilt Material's field of the name it had last, which the jar's copy declares")
    void readsTheRebuiltMaterialOn263() throws Exception {
        Path input = Files.createDirectories(dir.resolve("in")).resolve("creativecore.jar");
        Map<String, byte[]> mod = new LinkedHashMap<>();
        mod.put("fabric.mod.json", ("{\"schemaVersion\":1,\"id\":\"creativecore\",\"version\":\"2.6.12\","
                + "\"depends\":{\"minecraft\":\"1.18.2\",\"fabricloader\":\">=0.12.0\"}}").getBytes(StandardCharsets.UTF_8));
        mod.put("test/mod/MaterialUtils.class", materialReads());
        Files.write(input, LoaderApiFixtures.jar(mod));
        Path output = dir.resolve("out.jar");

        CliHarness.transform(input, output, "26.3");

        try (JarFile jar = new JarFile(output.toFile())) {
            List<FieldInsnNode> reads = reads(node(jar.getInputStream(jar.getJarEntry("test/mod/MaterialUtils.class")).readAllBytes()));
            assertEquals(IDS.size(), reads.size());
            String owner = reads.get(0).owner;
            assertTrue(owner.endsWith("net/minecraft/world/level/material/Material"), "the jar's own Material: " + owner);
            ClassNode material = node(jar.getInputStream(jar.getJarEntry(owner + ".class")).readAllBytes());
            List<String> declared = material.fields.stream().map(field -> field.name).toList();
            List<String> names = new ArrayList<>();
            for (FieldInsnNode read : reads) {
                names.add(read.name);
                assertTrue(declared.contains(read.name), owner + " declares " + read.name);
            }
            assertEquals(List.copyOf(IDS.values()).stream().sorted().toList(), names.stream().sorted().toList());
        }
    }

    @Test
    @DisplayName("On a 1.20 to 1.21.11 Fabric host each id reads a polyfill constant that exists, distinct from the others")
    void readsThePolyfillBeforeTwentySix() throws Exception {
        RetromodTransformer t = RetromodTransformer.getInstance();
        t.clearRedirectsForTesting();
        t.registerClassRedirect(MATERIAL, "com/retromod/polyfill/fabric/MaterialPolyfill");

        List<FieldInsnNode> reads = reads(node(t.transformClass(materialReads(), "test/mod/MaterialUtils")));

        assertEquals(IDS.size(), reads.size());
        List<Object> constants = new ArrayList<>();
        for (FieldInsnNode read : reads) {
            assertEquals("com/retromod/polyfill/fabric/MaterialPolyfill", read.owner);
            constants.add(MaterialPolyfill.class.getField(read.name).get(null));
        }
        assertEquals(IDS.size(), constants.stream().distinct().count(), "every constant is its own material");
    }

    /** {@code static Object[] read()} reading each constant in {@link #IDS} as a Fabric 1.18.2 mod compiled it. */
    private static byte[] materialReads() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, "test/mod/MaterialUtils", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "read", "()[Ljava/lang/Object;", null, null);
        mv.visitCode();
        mv.visitLdcInsn(IDS.size());
        mv.visitTypeInsn(Opcodes.ANEWARRAY, "java/lang/Object");
        int index = 0;
        for (String id : IDS.keySet()) {
            mv.visitInsn(Opcodes.DUP);
            mv.visitLdcInsn(index++);
            mv.visitFieldInsn(Opcodes.GETSTATIC, MATERIAL, id, "L" + MATERIAL + ";");
            mv.visitInsn(Opcodes.AASTORE);
        }
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static List<FieldInsnNode> reads(ClassNode node) {
        List<FieldInsnNode> reads = new ArrayList<>();
        for (var method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof FieldInsnNode field && field.getOpcode() == Opcodes.GETSTATIC) reads.add(field);
            }
        }
        return reads;
    }

    private static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }
}
