/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.loaderapi.LoaderApiContext;
import com.retromod.loaderapi.LoaderApiRuntime;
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
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A 1.20 to 1.21.1 cape callback, which took the player, reaches 26.x's callback, which passes the player's render state. */
class CapeRenderRowsTest {

    private static final String CAPE = CapeRenderRows.CAPE;
    private static final String HELPER = CapeRenderRows.HELPER;
    private static final String OLD_DESC = CapeRenderRows.OLD_DESC;
    private static final String MOD_CLASS = "test/oldmod/ModelSetup";

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @BeforeEach
    void registerRuntime() {
        transformer.clearRedirectsForTesting();
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        LoaderApiRuntime.prepareForced(transformer, new LoaderApiContext("fabric", "26.4", LoaderApiContext.TransformPath.TEST, null));
    }

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        transformer.setModSourceVersion(null);
        transformer.clearRedirectsForTesting();
    }

    @Test
    @DisplayName("An old cape lambda is built as the rebuilt callback, typed as the host callback again")
    void oldLambdaIsAdapted() {
        transformer.setModSourceVersion("1.20.1");
        InvokeDynamicInsnNode lambda = PreparablePluginRowsTest.lambda(transform(
                PreparablePluginRowsTest.lambdaClass(CAPE, "allowCapeRender", OLD_DESC)));
        assertEquals("()L" + HELPER + "$AllowCapeRender;", lambda.desc);
        MethodInsnNode wrap = (MethodInsnNode) lambda.getNext();
        assertEquals(HELPER + ".wrap", wrap.owner + "." + wrap.name);
    }

    @Test
    @DisplayName("An old callback class takes the rebuilt callback; a 1.21.2 one keeps the host's")
    void oldClassTakesTheRebuiltCallback() {
        transformer.setModSourceVersion("1.20.1");
        assertEquals(List.of(HELPER + "$AllowCapeRender"), transform(implementing()).interfaces);
        transformer.setModSourceVersion("1.21.2");
        assertEquals(List.of(CAPE), transform(implementing()).interfaces);
    }

    @Test
    @DisplayName("An old call reaches the helper, which asks an old callback with the player")
    void oldCallReachesTheHelper() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, MOD_CLASS, null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "ask", "(L" + CAPE + ";)Z", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, CAPE, "allowCapeRender", OLD_DESC, true);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        MethodInsnNode call = null;
        for (MethodNode method : transform(cw.toByteArray()).methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode found) call = found;
            }
        }
        assertEquals(HELPER + ".allowCapeRender(L" + CAPE + ";" + OLD_DESC.substring(1), call.owner + "." + call.name + call.desc);
    }

    // ---- fixtures ----

    private ClassNode transform(byte[] bytes) {
        byte[] out = transformer.transformClass(bytes, MOD_CLASS);
        ClassNode node = new ClassNode();
        new ClassReader(out != null ? out : bytes).accept(node, 0);
        return node;
    }

    // A class that implements the old callback with its old method.
    private static byte[] implementing() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, MOD_CLASS, null, "java/lang/Object", new String[] {CAPE});
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "allowCapeRender", OLD_DESC, null, null);
        mv.visitCode();
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }
}
