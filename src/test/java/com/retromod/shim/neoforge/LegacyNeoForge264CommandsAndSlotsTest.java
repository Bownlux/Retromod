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
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** On NeoForge 26.4 an old command listener reads a view of the parsed command, and an old resource slot gets its section. */
class LegacyNeoForge264CommandsAndSlotsTest {

    private static final String EVENT = "net/neoforged/neoforge/event/CommandEvent";
    private static final String RESULTS = "Lcom/mojang/brigadier/ParseResults;";
    private static final String SLOT = "net/neoforged/neoforge/transfer/item/ResourceHandlerSlot";
    private static final String OLD_SLOT_ARGS = "Lnet/neoforged/neoforge/transfer/ResourceHandler;Lnet/neoforged/neoforge/transfer/IndexModifier;III";
    private static final String SECTION = "net/minecraft/world/inventory/Slot$Section";

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        transformer.clearRedirectsForTesting();
    }

    @Test
    void anOldCommandListenerReadsAndHandsBackTheView() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        LegacyNeoForge264Bridge.register(transformer);
        ClassNode out = node(transformer.transformClass(listener(), "mod/Commands.class"));

        List<String> calls = calls(out, LegacyNeoForge264Bridge.COMMAND_RESULTS);
        assertEquals(List.of("getParseResults(L" + EVENT + ";)" + RESULTS, "setParseResults(L" + EVENT + ";" + RESULTS + ")V"), calls);
        ClassNode view = node(transformer.getSyntheticClasses().get(LegacyNeoForge264Bridge.COMMAND_RESULTS));
        for (String call : calls) {
            assertTrue(view.methods.stream().anyMatch(m -> (m.name + m.desc).equals(call)), "the view declares " + call);
        }
    }

    @Test
    void anOldResourceSlotIsAContainerSlot() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        LegacyNeoForge264Bridge.register(transformer);
        ClassNode out = node(transformer.transformClass(slotMaker(), "mod/Slots.class"));

        MethodNode make = out.methods.stream().filter(m -> m.name.equals("make")).findFirst().orElseThrow();
        MethodInsnNode constructor = null;
        FieldInsnNode section = null;
        for (AbstractInsnNode insn : make.instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(SLOT) && call.name.equals("<init>")) constructor = call;
            if (insn instanceof FieldInsnNode field && field.owner.equals(SECTION)) section = field;
        }
        assertNotNull(constructor);
        assertEquals("(" + OLD_SLOT_ARGS + "L" + SECTION + ";)V", constructor.desc, "26.4's constructor takes the section last");
        assertNotNull(section, "the section is pushed before the call");
        assertEquals("CONTAINER", section.name);
    }

    // ---- helpers ----

    private static byte[] listener() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V21, ACC_PUBLIC | ACC_SUPER, "mod/Commands", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "onCommand", "(L" + EVENT + ";)V", null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitMethodInsn(INVOKEVIRTUAL, EVENT, "getParseResults", "()" + RESULTS, false);
        mv.visitMethodInsn(INVOKEVIRTUAL, EVENT, "setParseResults", "(" + RESULTS + ")V", false);
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] slotMaker() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V21, ACC_PUBLIC | ACC_SUPER, "mod/Slots", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "make", "()Ljava/lang/Object;", null, null);
        mv.visitCode();
        mv.visitTypeInsn(NEW, SLOT);
        mv.visitInsn(DUP);
        mv.visitInsn(ACONST_NULL);
        mv.visitInsn(ACONST_NULL);
        mv.visitInsn(ICONST_0);
        mv.visitInsn(ICONST_1);
        mv.visitInsn(ICONST_2);
        mv.visitMethodInsn(INVOKESPECIAL, SLOT, "<init>", "(" + OLD_SLOT_ARGS + ")V", false);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static List<String> calls(ClassNode node, String owner) {
        List<String> found = new ArrayList<>();
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call && call.owner.equals(owner)) found.add(call.name + call.desc);
            }
        }
        return found;
    }

    private static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }
}
