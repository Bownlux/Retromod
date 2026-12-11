/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

import java.util.ArrayList;
import java.util.List;

import static com.retromod.shim.neoforge.LegacyScreenRenderEvents264.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** A 26.3 screen that posts its own background or foreground event builds 26.4's, which reads mouse and tick from the graphics. */
class LegacyScreenRenderEvents264Test {

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        transformer.clearRedirectsForTesting();
    }

    @Test
    void anOldEventConstructorBuildsTheNewEvent() throws Exception {
        register(transformer, name -> event(NEW_DESC));
        ClassNode out = node(transformer.transformClass(screen(), "mod/Screen.class"));

        List<String> calls = new ArrayList<>();
        for (MethodNode method : out.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call) calls.add(call.owner + "." + call.name);
            }
        }
        assertEquals(List.of(HELPER + ".foreground"), calls, "the old constructor goes through the factory");
        ClassNode helper = node(transformer.getSyntheticClasses().get(HELPER));
        for (MethodNode factory : helper.methods) new Analyzer<>(new BasicVerifier()).analyze(helper.name, factory);
    }

    @Test
    void aHostWithTheOldConstructorKeepsIt() {
        assertFalse(hostDropsMouse(event(OLD_DESC)), "NeoForge 26.3");
        assertTrue(hostDropsMouse(event(NEW_DESC)), "NeoForge 26.4");
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        assertFalse(hostDropsMouse(null), "an offline 26.3 target");
    }

    private static ClassNode event(String constructor) {
        ClassNode node = new ClassNode();
        node.name = RENDER + "$Foreground";
        node.methods.add(new MethodNode(ACC_PUBLIC, "<init>", constructor, null, null));
        return node;
    }

    private static byte[] screen() {
        String event = RENDER + "$Foreground";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V21, ACC_PUBLIC | ACC_SUPER, "mod/Screen", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "post", "()Ljava/lang/Object;", null, null);
        mv.visitCode();
        mv.visitTypeInsn(NEW, event);
        mv.visitInsn(DUP);
        mv.visitInsn(ACONST_NULL);
        mv.visitInsn(ACONST_NULL);
        mv.visitInsn(ICONST_1);
        mv.visitInsn(ICONST_2);
        mv.visitInsn(FCONST_0);
        mv.visitMethodInsn(INVOKESPECIAL, event, "<init>", OLD_DESC, false);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }
}
