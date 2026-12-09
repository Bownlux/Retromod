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
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** 1.20.4 world saved data on a 1.21.1 Fabric host: the old type constructor and the old save (#443, Cardinal Components 5). */
class Pre1_20_5SavedDataBridgeTest {

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();

    @BeforeEach
    void register() {
        transformer.clearRedirectsForTesting();
        Pre1_20_5SavedDataBridge.registerRedirects(transformer);
    }

    @AfterEach
    void clear() {
        transformer.clearRedirectsForTesting();
    }

    @Test
    @DisplayName("the 1.20.4 type constructor becomes the factory that wraps the one-argument loader")
    void oldTypeConstructorGoesToTheFactory() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, "cca/State", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "type",
                "(Ljava/util/function/Supplier;Ljava/util/function/Function;)Ljava/lang/Object;", null, null);
        mv.visitCode();
        mv.visitTypeInsn(NEW, Pre1_20_5SavedDataBridge.TYPE);
        mv.visitInsn(DUP);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitVarInsn(ALOAD, 1);
        mv.visitInsn(ACONST_NULL);
        mv.visitMethodInsn(INVOKESPECIAL, Pre1_20_5SavedDataBridge.TYPE, "<init>", Pre1_20_5SavedDataBridge.OLD_TYPE_INIT,
                false);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();

        MethodNode type = method(transformer.transformClass(cw.toByteArray(), "cca/State"), "type");
        MethodInsnNode call = calls(type).stream().filter(c -> c.getOpcode() == INVOKESTATIC).findFirst().orElseThrow();
        assertEquals(Pre1_20_5SavedDataBridge.FACTORY, call.owner);
        assertEquals(Pre1_20_5SavedDataBridge.TYPE_FACTORY, call.desc);
        assertTrue(calls(type).stream().noneMatch(c -> c.name.equals("<init>")), "no call to the removed constructor is left");
    }

    @Test
    @DisplayName("a saved data class with only the old writeNbt gains the override the host calls, which runs it")
    void oldSaveGetsTheHostOverride() throws Exception {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, "cca/State", null, Pre1_20_5SavedDataBridge.SAVED_DATA, null);
        MethodVisitor save = cw.visitMethod(ACC_PUBLIC, "method_75", Pre1_20_5SavedDataBridge.OLD_SAVE, null, null);
        save.visitCode();
        save.visitVarInsn(ALOAD, 1);
        save.visitInsn(ARETURN);
        save.visitMaxs(0, 0);
        save.visitEnd();
        cw.visitEnd();
        byte[] state = cw.toByteArray();

        try (var jar = transformer.pushJarClassBytesProvider(Map.of("cca/State", state)::get)) {
            ClassNode node = read(Pre1_20_5SavedDataBridge.apply(state));
            MethodNode bridge = node.methods.stream()
                    .filter(m -> m.desc.equals(Pre1_20_5SavedDataBridge.NEW_SAVE)).findFirst().orElseThrow();
            assertEquals("method_75", bridge.name);
            assertEquals(Pre1_20_5SavedDataBridge.OLD_SAVE, calls(bridge).get(0).desc, "the override runs the mod's own save");
            new Analyzer<>(new BasicVerifier()).analyze(node.name, bridge);
        }
    }

    @Test
    @DisplayName("a class outside saved data, or one that already has the new save, is left as it is")
    void othersStayUnchanged() {
        ClassWriter plain = new ClassWriter(0);
        plain.visit(V17, ACC_PUBLIC | ACC_SUPER, "cca/Other", null, "java/lang/Object", null);
        plain.visitMethod(ACC_PUBLIC | ACC_ABSTRACT, "method_75", Pre1_20_5SavedDataBridge.OLD_SAVE, null, null).visitEnd();
        plain.visitEnd();
        byte[] other = plain.toByteArray();
        try (var jar = transformer.pushJarClassBytesProvider(Map.of("cca/Other", other)::get)) {
            assertSame(other, Pre1_20_5SavedDataBridge.apply(other), "only a subclass of the host's saved data qualifies");
        }

        ClassWriter current = new ClassWriter(0);
        current.visit(V17, ACC_PUBLIC | ACC_ABSTRACT | ACC_SUPER, "cca/Current", null, Pre1_20_5SavedDataBridge.SAVED_DATA, null);
        current.visitMethod(ACC_PUBLIC | ACC_ABSTRACT, "method_75", Pre1_20_5SavedDataBridge.OLD_SAVE, null, null).visitEnd();
        current.visitMethod(ACC_PUBLIC | ACC_ABSTRACT, "method_75", Pre1_20_5SavedDataBridge.NEW_SAVE, null, null).visitEnd();
        current.visitEnd();
        byte[] both = current.toByteArray();
        assertSame(both, Pre1_20_5SavedDataBridge.apply(both));
    }

    @Test
    @DisplayName("the generated factory and loader pass the verifier")
    void generatedClassesVerify() throws Exception {
        for (byte[] generated : new byte[][]{Pre1_20_5SavedDataBridge.generateFactory(), Pre1_20_5SavedDataBridge.generateLoader()}) {
            ClassNode node = read(generated);
            for (MethodNode method : node.methods) {
                new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
            }
        }
        assertTrue(read(Pre1_20_5SavedDataBridge.generateLoader()).interfaces.contains("java/util/function/BiFunction"));
    }

    private static ClassNode read(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(byte[] bytes, String name) {
        return read(bytes).methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow();
    }

    private static java.util.List<MethodInsnNode> calls(MethodNode method) {
        java.util.List<MethodInsnNode> calls = new java.util.ArrayList<>();
        for (var insn : method.instructions) {
            if (insn instanceof MethodInsnNode call) calls.add(call);
        }
        return calls;
    }
}
