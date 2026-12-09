/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.fabric;

import com.retromod.core.RetromodTransformer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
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

import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** Gravity Changer 1.3.0's entity reads on a 1.21.1 Fabric host, where 1.20.5 moved them (#443). */
class Pre1_20_5EntityMembersBridgeTest {

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();

    @BeforeEach
    void register() {
        transformer.clearRedirectsForTesting();
        Pre1_20_5EntityMembersBridge.registerRedirects(transformer);
    }

    @AfterEach
    void clear() {
        transformer.clearRedirectsForTesting();
    }

    @Test
    @DisplayName("an EntityDimensions width or height read goes through the record accessor")
    void dimensionFieldsReadTheAccessors() {
        MethodInsnNode call = onlyCall(method("width", "(Lnet/minecraft/class_4048;)F", mv -> {
            mv.visitVarInsn(ALOAD, 0);
            mv.visitFieldInsn(GETFIELD, "net/minecraft/class_4048", "field_18067", "F");
            mv.visitInsn(FRETURN);
        }));
        assertEquals("net/minecraft/class_4048", call.owner);
        assertEquals("comp_2185", call.name, "the record component that holds the width");
        assertEquals("()F", call.desc);
    }

    @Test
    @DisplayName("LivingEntity.getRandom() reads Entity's, where 1.20.5 moved it")
    void getRandomMovesUp() {
        MethodInsnNode call = onlyCall(method("random", "(Lnet/minecraft/class_1309;)Ljava/lang/Object;", mv -> {
            mv.visitVarInsn(ALOAD, 0);
            mv.visitMethodInsn(INVOKEVIRTUAL, "net/minecraft/class_1309", "method_6051", "()Lnet/minecraft/class_5819;", false);
            mv.visitInsn(ARETURN);
        }));
        assertEquals("net/minecraft/class_1297", call.owner);
        assertEquals("method_59922", call.name);
    }

    @Test
    @DisplayName("Entity.getHandSlots() asks the living entity, and any other entity holds nothing")
    void handSlotsGoThroughTheHelper() throws Exception {
        MethodInsnNode call = onlyCall(method("hands", "(Lnet/minecraft/class_1297;)Ljava/lang/Iterable;", mv -> {
            mv.visitVarInsn(ALOAD, 0);
            mv.visitMethodInsn(INVOKEVIRTUAL, "net/minecraft/class_1297", "method_5877", "()Ljava/lang/Iterable;", false);
            mv.visitInsn(ARETURN);
        }));
        assertEquals(INVOKESTATIC, call.getOpcode());
        assertEquals(Pre1_20_5EntityMembersBridge.HELPER, call.owner);
        assertEquals(Pre1_20_5EntityMembersBridge.HELPER_SLOTS_DESC, call.desc);

        ClassNode helper = new ClassNode();
        new ClassReader(Pre1_20_5EntityMembersBridge.generateHelper()).accept(helper, 0);
        for (MethodNode m : helper.methods) new Analyzer<>(new BasicVerifier()).analyze(helper.name, m);
        assertTrue(java.util.Arrays.stream(helper.methods.get(0).instructions.toArray())
                .anyMatch(i -> i.getOpcode() == INSTANCEOF), "only a living entity has hands to read");
        // 1.21.11 dropped LivingEntity.getHandSlots() too, so the helper reads the two hands it still has.
        java.util.List<String> calls = java.util.Arrays.stream(helper.methods.get(0).instructions.toArray())
                .filter(MethodInsnNode.class::isInstance).map(i -> ((MethodInsnNode) i).name).toList();
        assertTrue(calls.contains("method_6047") && calls.contains("method_6079"), calls.toString());
        assertFalse(calls.contains("method_5877"), "LivingEntity.getHandSlots() is gone on 1.21.11: " + calls);
    }

    /** A class with one static method, transformed. */
    private MethodNode method(String name, String desc, Consumer<MethodVisitor> body) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, "grav/Uses", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, name, desc, null, null);
        mv.visitCode();
        body.accept(mv);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        ClassNode out = new ClassNode();
        new ClassReader(transformer.transformClass(cw.toByteArray(), "grav/Uses")).accept(out, 0);
        return out.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow();
    }

    private static MethodInsnNode onlyCall(MethodNode method) {
        MethodInsnNode found = null;
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call) {
                assertNull(found, "one call expected in " + method.name);
                found = call;
            }
        }
        assertNotNull(found, "no call left in " + method.name);
        return found;
    }
}
