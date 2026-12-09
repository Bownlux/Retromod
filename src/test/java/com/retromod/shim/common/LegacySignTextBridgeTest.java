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

/** A sign block entity that asks itself for the default text, as Farmer's Delight's canvas sign does, on 26.3. */
class LegacySignTextBridgeTest {

    private static final String MOD_SIGN = "mod/CanvasSignBlockEntity";
    private final String previousHost = RetromodVersion.TARGET_MC_VERSION;
    private final RetromodTransformer transformer = RetromodTransformer.getInstance();

    @AfterEach
    void reset() {
        RetromodVersion.TARGET_MC_VERSION = previousHost;
        transformer.clearRedirectsForTesting();
    }

    @Test
    @DisplayName("on 26.3 the subclass's own call reads the empty sign text through the helper")
    void subclassCallGoesToTheHelper() {
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        transformer.clearRedirectsForTesting();
        LegacySignTextBridge.register(transformer);

        // The jar pass lets the transformer read the mod's own classes, which proves the hierarchy.
        byte[] modSign = modSign();
        ClassNode out = new ClassNode();
        try (var scope = transformer.pushJarClassBytesProvider(name -> name.equals(MOD_SIGN) ? modSign : null)) {
            new ClassReader(transformer.transformClass(modSign, MOD_SIGN)).accept(out, 0);
        }
        MethodInsnNode call = null;
        for (MethodNode method : out.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode candidate && candidate.name.equals("createDefaultSignText")) call = candidate;
            }
        }
        assertNotNull(call);
        assertEquals(INVOKESTATIC, call.getOpcode());
        assertEquals(LegacySignTextBridge.HELPER, call.owner);
        new ClassReader(transformer.getSyntheticClasses().get(LegacySignTextBridge.HELPER))
                .accept(new CheckClassAdapter(new ClassWriter(0), false), 0);
    }

    @Test
    @DisplayName("a host that still has the method, such as 1.21.11, keeps the call")
    void olderHostKeepsTheCall() {
        RetromodVersion.TARGET_MC_VERSION = "1.21.11";
        transformer.clearRedirectsForTesting();
        LegacySignTextBridge.register(transformer);
        assertFalse(transformer.getSyntheticClasses().containsKey(LegacySignTextBridge.HELPER));

        ClassNode readable = new ClassNode();
        readable.methods.add(new MethodNode(ACC_PROTECTED, "createDefaultSignText", LegacySignTextBridge.OLD_DESC, null, null));
        assertFalse(LegacySignTextBridge.hostLacksDefault(readable, "26.3"), "a readable host decides by its own method");
        assertTrue(LegacySignTextBridge.hostLacksDefault(new ClassNode(), "1.21.11"));
    }

    /** {@code class CanvasSignBlockEntity extends SignBlockEntity { SignText dark() { return createDefaultSignText(); } }}. */
    private static byte[] modSign() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, MOD_SIGN, null, LegacySignTextBridge.SIGN, null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, "dark", LegacySignTextBridge.OLD_DESC, null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitMethodInsn(INVOKEVIRTUAL, MOD_SIGN, "createDefaultSignText", LegacySignTextBridge.OLD_DESC, false);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }
}
