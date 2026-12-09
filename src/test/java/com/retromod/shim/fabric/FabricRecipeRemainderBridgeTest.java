/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.fabric;

import com.retromod.core.ClassResourceInspector;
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

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Decocraft 3.0.7's decomposer asks Fabric API 1.20.1 for a stack's recipe remainder, which Fabric API 26.x answers per stack as a template (#448). */
class FabricRecipeRemainderBridgeTest {

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private String savedTarget;

    @BeforeEach
    void setUp() {
        savedTarget = RetromodVersion.TARGET_MC_VERSION;
        transformer.clearRedirectsForTesting();
    }

    @AfterEach
    void tearDown() {
        ClassResourceInspector.setOfflineHost(null);
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        transformer.clearRedirectsForTesting();
    }

    @Test
    @DisplayName("on 26.3 an old call on the stack or on Fabric's interface reaches the per-stack helper")
    void oldCallsReachThePerStackHelper() {
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        FabricRecipeRemainderBridge.register(transformer);

        List<String> calls = calls(transformer.transformClass(oldCalls(), "test/Decomposer"));

        String helper = FabricRecipeRemainderBridge.HELPER + ".getRecipeRemainder" + FabricRecipeRemainderBridge.HELPER_DESC;
        assertEquals(List.of(helper, helper), calls, "both owners must reach the helper");
        assertTrue(transformer.getSyntheticClasses().containsKey(FabricRecipeRemainderBridge.HELPER), "the helper ships with the mod");
    }

    @Test
    @DisplayName("a host whose Fabric API still has the old call keeps it")
    void hostWithTheOldCallKeepsIt() {
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        ClassResourceInspector.setOfflineHost(hostWithOldCall());
        FabricRecipeRemainderBridge.register(transformer);

        List<String> calls = calls(transformer.transformClass(oldCalls(), "test/Decomposer"));

        assertTrue(calls.contains(FabricRecipeRemainderBridge.STACK + ".getRecipeRemainder" + FabricRecipeRemainderBridge.OLD_DESC), calls.toString());
    }

    /** {@code stack.getRecipeRemainder()} on the stack, then on the interface, as javac writes each. */
    private static byte[] oldCalls() {
        String stack = FabricRecipeRemainderBridge.STACK;
        String fabric = FabricRecipeRemainderBridge.FABRIC_STACK;
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "test/Decomposer", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "run", "(L" + stack + ";L" + fabric + ";)V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, stack, "getRecipeRemainder", FabricRecipeRemainderBridge.OLD_DESC, false);
        mv.visitInsn(Opcodes.POP);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, fabric, "getRecipeRemainder", FabricRecipeRemainderBridge.OLD_DESC, true);
        mv.visitInsn(Opcodes.POP);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static List<String> calls(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        List<String> calls = new ArrayList<>();
        for (AbstractInsnNode insn : node.methods.stream().filter(m -> m.name.equals("run")).findFirst().orElseThrow().instructions) {
            if (insn instanceof MethodInsnNode call) calls.add(call.owner + "." + call.name + call.desc);
        }
        return calls;
    }

    /** A host class loader whose Fabric API interface still declares the old call. */
    private static ClassLoader hostWithOldCall() {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT, FabricRecipeRemainderBridge.FABRIC_STACK,
                null, "java/lang/Object", null);
        cw.visitMethod(Opcodes.ACC_PUBLIC, "getRecipeRemainder", FabricRecipeRemainderBridge.OLD_DESC, null, null).visitEnd();
        cw.visitEnd();
        byte[] bytes = cw.toByteArray();
        return new ClassLoader(null) {
            @Override
            public InputStream getResourceAsStream(String name) {
                return name.equals(FabricRecipeRemainderBridge.FABRIC_STACK + ".class") ? new ByteArrayInputStream(bytes) : null;
            }
        };
    }
}
