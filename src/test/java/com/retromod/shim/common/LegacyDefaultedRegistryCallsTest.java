/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** A 1.20.4 mod's calls through DefaultedRegistry reach Registry once the potion registry is plain (Moonlight, Jade). */
class LegacyDefaultedRegistryCallsTest {

    private static final String DEFAULTED = "net/minecraft/core/DefaultedRegistry";
    private static final String REGISTRY = "net/minecraft/core/Registry";
    private static final String ID_MAP = "net/minecraft/core/IdMap";
    private static final String BUILT_INS = "net/minecraft/core/registries/BuiltInRegistries";
    private static final String KEY = "Lnet/minecraft/resources/Identifier;";

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();

    @TempDir
    Path dir;

    @AfterEach
    void reset() {
        ClassResourceInspector.setOfflineHost(null);
        transformer.clearRedirectsForTesting();
    }

    @Test
    @DisplayName("getKey, getId and iterator go to Registry; getDefaultKey, which only DefaultedRegistry has, stays")
    void sharedMethodsGoToRegistry() throws Exception {
        List<String> calls = callsOnHost(REGISTRY);
        assertTrue(calls.contains(REGISTRY + ".getKey(Ljava/lang/Object;)" + KEY), calls.toString());
        assertTrue(calls.contains(REGISTRY + ".getId(Ljava/lang/Object;)I"), "IdMap's method, inherited: " + calls);
        assertTrue(calls.contains(REGISTRY + ".iterator()Ljava/util/Iterator;"), calls.toString());
        assertTrue(calls.contains(DEFAULTED + ".getDefaultKey()" + KEY), calls.toString());
    }

    @Test
    @DisplayName("a host whose potion registry is still defaulted keeps every call as written")
    void defaultedPotionsKeepTheCalls() throws Exception {
        List<String> calls = callsOnHost(DEFAULTED);
        assertTrue(calls.contains(DEFAULTED + ".getKey(Ljava/lang/Object;)" + KEY), calls.toString());
        assertFalse(calls.stream().anyMatch(call -> call.startsWith(REGISTRY + ".")), calls.toString());
    }

    private List<String> callsOnHost(String potionType) throws Exception {
        Path jar = dir.resolve(potionType.replace('/', '_') + ".jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            put(out, ID_MAP, iface(ID_MAP, new String[0], new String[][] {{"getId", "(Ljava/lang/Object;)I"}}));
            put(out, REGISTRY, iface(REGISTRY, new String[] {ID_MAP},
                    new String[][] {{"getKey", "(Ljava/lang/Object;)" + KEY}, {"keySet", "()Ljava/util/Set;"}}));
            put(out, DEFAULTED, iface(DEFAULTED, new String[] {REGISTRY},
                    new String[][] {{"getKey", "(Ljava/lang/Object;)" + KEY}, {"getDefaultKey", "()" + KEY}}));
            put(out, BUILT_INS, builtIns(potionType));
        }
        try (URLClassLoader host = new URLClassLoader(new URL[] {jar.toUri().toURL()}, null)) {
            ClassResourceInspector.setOfflineHost(host);
            transformer.clearRedirectsForTesting();
            LegacyDefaultedRegistryCalls.register(transformer, LegacyDefaultedRegistryCalls.MOJANG);
            ClassNode out = new ClassNode();
            new ClassReader(transformer.transformClass(modClass(), "mod/PotionNames")).accept(out, 0);
            List<String> calls = new ArrayList<>();
            for (AbstractInsnNode insn : out.methods.get(0).instructions) {
                if (insn instanceof MethodInsnNode call) calls.add(call.owner + "." + call.name + call.desc);
            }
            return calls;
        }
    }

    /** A mod that reads the potion registry as DefaultedRegistry, as code built for 1.20.4 did, and calls four methods. */
    private static byte[] modClass() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC, "mod/PotionNames", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "names", "(L" + DEFAULTED + ";Ljava/lang/Object;)V", null, null);
        mv.visitCode();
        String[][] calls = {{"getKey", "(Ljava/lang/Object;)" + KEY}, {"getId", "(Ljava/lang/Object;)I"},
                {"iterator", "()Ljava/util/Iterator;"}, {"getDefaultKey", "()" + KEY}};
        for (String[] call : calls) {
            mv.visitVarInsn(ALOAD, 0);
            if (call[1].startsWith("(Ljava")) mv.visitVarInsn(ALOAD, 1);
            mv.visitMethodInsn(INVOKEINTERFACE, DEFAULTED, call[0], call[1], true);
            mv.visitInsn(POP);
        }
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] iface(String name, String[] parents, String[][] methods) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(V17, ACC_PUBLIC | ACC_ABSTRACT | ACC_INTERFACE, name, null, "java/lang/Object", parents);
        for (String[] method : methods) {
            cw.visitMethod(ACC_PUBLIC | ACC_ABSTRACT, method[0], method[1], null, null).visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] builtIns(String potionType) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(V17, ACC_PUBLIC, BUILT_INS, null, "java/lang/Object", null);
        cw.visitField(ACC_PUBLIC | ACC_STATIC | ACC_FINAL, "POTION", "L" + potionType + ";", null, null).visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void put(JarOutputStream out, String name, byte[] bytes) throws Exception {
        out.putNextEntry(new JarEntry(name + ".class"));
        out.write(bytes);
        out.closeEntry();
    }
}
