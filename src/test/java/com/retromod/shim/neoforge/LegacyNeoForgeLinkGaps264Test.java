/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.util.McReflect;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.BasicVerifier;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A NeoForge 26.3 mod's fluid resource type reads and boat fluid overrides reach NeoForge 26.4's holder forms. */
class LegacyNeoForgeLinkGaps264Test {

    private static final String TYPE = "Lnet/neoforged/neoforge/fluids/FluidType;";
    private static final String LEGACY_TYPE = "L" + LegacyNeoForgeLinkGaps264.TYPE + ";";
    private static final String STATE = "Lnet/minecraft/world/level/material/FluidState;";
    private static final String HOLDER = "Lnet/minecraft/core/Holder;";
    private static final String CHEST_BOAT = "net/minecraft/world/entity/vehicle/boat/AbstractChestBoat";

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;
    private final boolean savedForge = McReflect.isForceForge();
    private final boolean savedNeoForge = McReflect.isForceNeoForge();

    @BeforeEach
    void neoForge264() {
        McReflect.setForceForge(false);
        McReflect.setForceNeoForge(true);
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        transformer.clearRedirectsForTesting();
        new NeoForge_26_3_to_26_4().registerRedirects(transformer);
    }

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        McReflect.setForceForge(savedForge);
        McReflect.setForceNeoForge(savedNeoForge);
        transformer.clearRedirectsForTesting();
    }

    @Test
    void aFluidResourceTypeReadGoesToTheRebuiltType() {
        String resource = LegacyNeoForgeLinkGaps264.RESOURCE;
        ClassWriter cw = writer("probe/TankRenderer", "java/lang/Object");
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "type", "(L" + resource + ";)" + TYPE, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, resource, "getFluidType", "()" + TYPE, false);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        ClassNode out = read(transformer.transformClass(cw.toByteArray(), "probe/TankRenderer"));

        assertTrue(calls(method(out, "type", null), LegacyNeoForgeLinkGaps264.HOLDERS, "getFluidType",
                "(L" + resource + ";)" + LEGACY_TYPE), "NeoForge 26.4's resource has no fluid type; its fluid's old type stands in");
    }

    @Test
    void anOldBoatAnswersTheHolderHookAndItsSuperCallsReachIt() {
        ClassWriter cw = writer("probe/SeaBoat", CHEST_BOAT);
        override(cw, "(" + STATE + ")Z");
        override(cw, "(" + TYPE + ")Z");
        cw.visitEnd();
        byte[] out = transformer.transformClass(cw.toByteArray(), "probe/SeaBoat");
        ClassNode boat = read(out);

        MethodNode bridge = method(boat, "canBoatInFluid", "(" + HOLDER + ")Z");
        assertNotNull(bridge, "NeoForge 26.4 asks a boat about a fluid holder");
        assertTrue(calls(bridge, "probe/SeaBoat", "canBoatInFluid", "(" + STATE + ")Z"), "the fluid state override answers it");
        assertTrue(calls(method(boat, "canBoatInFluid", "(" + STATE + ")Z"), CHEST_BOAT, "canBoatInFluid", "(" + HOLDER + ")Z"),
                "the state override's super call reaches the holder hook");
        assertTrue(calls(method(boat, "canBoatInFluid", "(" + LEGACY_TYPE + ")Z"), CHEST_BOAT, "canBoatInFluid", "(" + HOLDER + ")Z"),
                "so does the fluid type override's");
        for (MethodNode method : boat.methods) {
            try {
                new Analyzer<>(new BasicVerifier()).analyze(boat.name, method);
            } catch (AnalyzerException e) {
                throw new AssertionError(method.name + method.desc + ": " + e.getMessage(), e);
            }
        }
    }

    // public boolean canBoatInFluid(arg) { return super.canBoatInFluid(arg); }
    private static void override(ClassWriter cw, String desc) {
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "canBoatInFluid", desc, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, CHEST_BOAT, "canBoatInFluid", desc, false);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static ClassWriter writer(String name, String superName) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, superName, null);
        return cw;
    }

    private static ClassNode read(byte[] bytes) {
        assertNotNull(bytes, "the class must be transformed");
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name, String desc) {
        MethodNode found = node.methods.stream().filter(m -> m.name.equals(name) && (desc == null || m.desc.equals(desc)))
                .findFirst().orElse(null);
        assertNotNull(found, name + (desc == null ? "" : desc) + " must exist");
        return found;
    }

    private static boolean calls(MethodNode method, String owner, String name, String desc) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(owner) && call.name.equals(name) && call.desc.equals(desc)) {
                return true;
            }
        }
        return false;
    }
}
