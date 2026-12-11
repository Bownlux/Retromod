/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.List;

import static com.retromod.shim.neoforge.LegacyFluidHookAdapter.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** An old entity's fluid type override gets NeoForge 26.4's per-fluid hook only where it is an entity without one. */
class LegacyFluidHookAdapterTest {

    private static final String OLD = "(" + L_TYPE + ")Z";
    private static final String NEW = "(" + L_FLUID + ")Z";

    @Test
    void anEntityOverrideGetsTheHookOnce() {
        ClassNode out = node(apply(entity("mod/Crab", false), (child, ancestor) -> true));
        assertEquals(1, count(out, "isPushedByFluid", NEW), "the 26.4 hook is added");
        assertNotNull(find(out, "isPushedByFluid", OLD), "the old override stays for the hook to call");

        ClassNode both = node(apply(entity("mod/Both", true), (child, ancestor) -> true));
        assertEquals(1, count(both, "isPushedByFluid", NEW), "a class written for both shapes keeps its own hook");
    }

    @Test
    void aClassOutsideTheEntityHierarchyIsLeftAlone() {
        byte[] source = entity("mod/NotAnEntity", false);
        assertSame(source, apply(source, (child, ancestor) -> false));
    }

    // ---- helpers ----

    // A class extending a host mob with the old override, and with 26.4's hook too when {@code both}.
    private static byte[] entity(String name, boolean both) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V21, ACC_PUBLIC | ACC_SUPER, name, null, "net/minecraft/world/entity/animal/Animal", null);
        for (String desc : both ? List.of(OLD, NEW) : List.of(OLD)) {
            MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, "isPushedByFluid", desc, null, null);
            mv.visitCode();
            mv.visitInsn(ICONST_0);
            mv.visitInsn(IRETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static MethodNode find(ClassNode node, String name, String desc) {
        return node.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(desc)).findFirst().orElse(null);
    }

    private static long count(ClassNode node, String name, String desc) {
        return node.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(desc)).count();
    }

    private static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }
}
