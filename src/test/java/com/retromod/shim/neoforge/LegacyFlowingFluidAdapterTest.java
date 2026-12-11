/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.ArrayList;
import java.util.List;

import static com.retromod.shim.neoforge.LegacyFlowingFluidAdapter.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** A 26.3 flowing fluid subclass keeps 26.4's single fluid intact: its source and level answers and added level step aside. */
class LegacyFlowingFluidAdapterTest {

    private static final String PROPERTY = "net/minecraft/world/level/block/state/properties/Property";

    @Test
    void anOldFlowingFormStepsAsideForTheNewFluid() {
        ClassNode out = node(apply(flowing("mod/GooFlowing", STAND_IN + "$Flowing"), (child, ancestor) -> false));

        assertNull(method(out, "isSource"), "26.4's fluid answers isSource from the state");
        assertNull(method(out, "getAmount"), "and getAmount from the level");
        MethodNode kept = method(out, RENAMED_PREFIX + "isSource");
        assertNotNull(kept, "the old answer stays under a private name");
        assertNotEquals(0, kept.access & ACC_PRIVATE);
        assertEquals(List.of(STAND_IN + ".addMissing"), calls(method(out, "createFluidStateDefinition")),
                "the old level add skips a property the new fluid already has");
    }

    @Test
    void aDeeperSubclassIsFoundThroughTheOldBase() {
        byte[] source = flowing("mod/GooSource", "lib/LibraryFluid");
        ClassNode out = node(apply(source, (child, ancestor) -> child.equals("lib/LibraryFluid") && ancestor.equals(OLD_NEO)));
        assertNull(method(out, "isSource"), "a library's own flowing fluid base sits on the old NeoForge one");

        assertSame(source, apply(source, (child, ancestor) -> false), "a fluid outside the old hierarchy is left alone");
    }

    // ---- helpers ----

    // A 26.3 flowing form: isSource false, getAmount from the level, and the level property added to the state definition.
    private static byte[] flowing(String name, String superName) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V21, ACC_PUBLIC | ACC_SUPER, name, null, superName, null);
        MethodVisitor isSource = cw.visitMethod(ACC_PUBLIC, "isSource", STATE + "Z", null, null);
        isSource.visitCode();
        isSource.visitInsn(ICONST_0);
        isSource.visitInsn(IRETURN);
        isSource.visitMaxs(0, 0);
        isSource.visitEnd();
        MethodVisitor amount = cw.visitMethod(ACC_PUBLIC, "getAmount", STATE + "I", null, null);
        amount.visitCode();
        amount.visitInsn(ICONST_1);
        amount.visitInsn(IRETURN);
        amount.visitMaxs(0, 0);
        amount.visitEnd();
        MethodVisitor definition = cw.visitMethod(ACC_PROTECTED, "createFluidStateDefinition", STATE_DEFINITION, null, null);
        definition.visitCode();
        definition.visitVarInsn(ALOAD, 1);
        definition.visitInsn(ICONST_1);
        definition.visitTypeInsn(ANEWARRAY, PROPERTY);
        definition.visitMethodInsn(INVOKEVIRTUAL, BUILDER, "add", ADD, false);
        definition.visitInsn(POP);
        definition.visitInsn(RETURN);
        definition.visitMaxs(0, 0);
        definition.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElse(null);
    }

    private static List<String> calls(MethodNode method) {
        List<String> found = new ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call) found.add(call.owner + "." + call.name);
        }
        return found;
    }
}
