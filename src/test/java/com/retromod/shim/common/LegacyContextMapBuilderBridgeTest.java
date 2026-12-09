/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 26.3 made {@code ContextMap.Builder}'s constructor private and renamed its methods, which REI 21.11 and Traveler's Backpack call. */
class LegacyContextMapBuilderBridgeTest {

    private static final String MAP = LegacyContextMapBuilderBridge.MAP;
    private static final String BUILDER = LegacyContextMapBuilderBridge.BUILDER;
    private static final String KEY = "L" + LegacyContextMapBuilderBridge.KEY + ";";
    private static final String KEY_SET = "L" + LegacyContextMapBuilderBridge.KEY_SET + ";";

    private String savedTarget;
    private RetromodTransformer transformer;

    @BeforeEach
    void setUp() {
        savedTarget = RetromodVersion.TARGET_MC_VERSION;
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        transformer = RetromodTransformer.getInstance();
        transformer.clearRedirectsForTesting();
        new com.retromod.shim.neoforge.NeoForge_26_2_to_26_3().registerRedirects(transformer);
    }

    @AfterEach
    void tearDown() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        transformer.clearRedirectsForTesting();
    }

    @Test
    @DisplayName("an old builder chain is built through ContextMap.builder() and the 26.3 method names")
    void oldChainTakesTheNewBuilder() throws Exception {
        ClassNode out = read(transformer.transformClass(oldChain(), "test/mod/SlotContext"));
        MethodNode make = out.methods.stream().filter(m -> m.name.equals("make")).findFirst().orElseThrow();

        List<String> calls = new ArrayList<>();
        for (AbstractInsnNode insn : make.instructions) {
            if (insn instanceof MethodInsnNode call) calls.add(call.owner + "." + call.name);
            assertFalse(insn instanceof TypeInsnNode type && type.getOpcode() == Opcodes.NEW && type.desc.equals(BUILDER),
                    "the constructor is private on 26.3, so new ContextMap.Builder() fails with IllegalAccessError");
        }
        assertEquals(List.of(MAP + ".builder", BUILDER + ".set", BUILDER + ".set", LegacyContextMapBuilderBridge.HELPER
                + ".getParameter", BUILDER + ".get", BUILDER + ".buildAndValidate", MAP + ".get"), calls);
        for (MethodNode method : out.methods) new Analyzer<>(new BasicVerifier()).analyze(out.name, method);
    }

    @Test
    @DisplayName("the required read still throws for a missing key, as the old one did")
    void requiredReadKeepsItsFailure() throws Exception {
        ClassNode helper = read(LegacyContextMapBuilderBridge.generateHelper());
        MethodNode read = helper.methods.stream().filter(m -> m.name.equals("getParameter")).findFirst().orElseThrow();
        new Analyzer<>(new BasicVerifier()).analyze(helper.name, read);
        boolean throwsMissing = false;
        for (AbstractInsnNode insn : read.instructions) {
            if (insn instanceof TypeInsnNode type && type.desc.equals("java/util/NoSuchElementException")) throwsMissing = true;
        }
        assertTrue(throwsMissing, "26.3's get answers null, where getParameter threw NoSuchElementException");
    }

    /** {@code new Builder().withParameter(..).withOptionalParameter(..)}, both reads, {@code create(set)} and the map's optional read. */
    private static byte[] oldChain() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "test/mod/SlotContext", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "make",
                "(" + KEY + KEY_SET + ")Ljava/lang/Object;", null, null);
        mv.visitCode();
        mv.visitTypeInsn(Opcodes.NEW, BUILDER);
        mv.visitInsn(Opcodes.DUP);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, BUILDER, "<init>", "()V", false);
        for (String setter : new String[]{"withParameter", "withOptionalParameter"}) {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitLdcInsn("value");
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, BUILDER, setter, "(" + KEY + "Ljava/lang/Object;)L" + BUILDER + ";", false);
        }
        for (String read : new String[]{"getParameter", "getOptionalParameter"}) {
            mv.visitInsn(Opcodes.DUP);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, BUILDER, read, "(" + KEY + ")Ljava/lang/Object;", false);
            mv.visitInsn(Opcodes.POP);
        }
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, BUILDER, "create", "(" + KEY_SET + ")L" + MAP + ";", false);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, MAP, "getOptional", "(" + KEY + ")Ljava/lang/Object;", false);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static ClassNode read(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }
}
