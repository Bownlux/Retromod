/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.util.CheckClassAdapter;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** A 1.21.1 smithing template, as Deeper and Darker builds its Warden upgrade, on 1.21.2 and newer. */
class LegacySmithingTemplateBridgeTest {

    private static final String MOD_ITEMS = "mod/ModItems";
    private final String previousHost = RetromodVersion.TARGET_MC_VERSION;
    private final RetromodTransformer transformer = RetromodTransformer.getInstance();

    @AfterEach
    void reset() {
        RetromodVersion.TARGET_MC_VERSION = previousHost;
        transformer.clearRedirectsForTesting();
    }

    @Test
    @DisplayName("from 1.21.2 the old constructor builds the template through the factory, which verifies")
    void oldConstructorGoesThroughTheFactory() {
        RetromodVersion.TARGET_MC_VERSION = "1.21.11";
        transformer.clearRedirectsForTesting();
        LegacySmithingTemplateBridge.register(transformer);

        MethodInsnNode call = onlyCall(transformer.transformClass(modItems(), MOD_ITEMS));
        assertEquals(INVOKESTATIC, call.getOpcode());
        assertEquals(LegacySmithingTemplateBridge.FACTORY, call.owner);
        new ClassReader(transformer.getSyntheticClasses().get(LegacySmithingTemplateBridge.FACTORY))
                .accept(new CheckClassAdapter(new ClassWriter(0), false), 0);
    }

    @Test
    @DisplayName("1.21.1, which still has the constructor, keeps the call")
    void olderHostKeepsTheConstructor() {
        RetromodVersion.TARGET_MC_VERSION = "1.21.1";
        transformer.clearRedirectsForTesting();
        LegacySmithingTemplateBridge.register(transformer);

        assertEquals(INVOKESPECIAL, onlyCall(transformer.transformClass(modItems(), MOD_ITEMS)).getOpcode());
        assertFalse(transformer.getSyntheticClasses().containsKey(LegacySmithingTemplateBridge.FACTORY));
    }

    private static MethodInsnNode onlyCall(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call) return call;
            }
        }
        fail("the template must still be built");
        return null;
    }

    /** {@code static Object make(...) { return new SmithingTemplateItem(a, b, c, d, e, icons, icons, flags); }}. */
    private static byte[] modItems() {
        String desc = LegacySmithingTemplateBridge.OLD_DESC;
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V21, ACC_PUBLIC | ACC_SUPER, MOD_ITEMS, null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "make", desc.replace(")V", ")Ljava/lang/Object;"), null, null);
        mv.visitCode();
        mv.visitTypeInsn(NEW, LegacySmithingTemplateBridge.TEMPLATE);
        mv.visitInsn(DUP);
        for (int slot = 0; slot < 8; slot++) mv.visitVarInsn(ALOAD, slot);
        mv.visitMethodInsn(INVOKESPECIAL, LegacySmithingTemplateBridge.TEMPLATE, "<init>", desc, false);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }
}
