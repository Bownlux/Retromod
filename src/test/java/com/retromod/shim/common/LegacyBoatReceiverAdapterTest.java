/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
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

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** Old code that hands back a chest boat as a Boat, as Deeper and Darker's boat item does, on a 1.21.11-shaped host. */
class LegacyBoatReceiverAdapterTest {

    private static final String VEHICLE = "net/minecraft/world/entity/vehicle/boat/";
    private static final String BOAT = VEHICLE + "Boat";
    private static final String ABSTRACT = VEHICLE + "AbstractBoat";
    private static final String CHEST = VEHICLE + "ChestBoat";
    private static final String ENTITY = "net/minecraft/world/entity/Entity";
    private static final String ITEM = "mod/DDBoatItem";
    private static final String MOD_CHEST = "mod/DDChestBoat";

    @AfterEach
    void reset() {
        ClassResourceInspector.setOfflineHost(null);
    }

    @Test
    @DisplayName("a private method that returns a chest boat as a Boat returns AbstractBoat, and its caller follows")
    void chestBoatReturnIsRetyped() {
        ClassResourceInspector.setOfflineHost(host());
        byte[] chest = classOf(MOD_CHEST, CHEST);
        ClassNode out = new ClassNode();
        try (var scope = RetromodTransformer.getInstance().pushJarClassBytesProvider(name -> name.equals(MOD_CHEST) ? chest : null)) {
            new ClassReader(LegacyBoatReceiverAdapter.apply(boatItem())).accept(out, 0);
        }
        MethodNode getBoat = out.methods.stream().filter(m -> m.name.equals("getBoat")).findFirst().orElseThrow();
        assertEquals("()L" + ABSTRACT + ";", getBoat.desc);
        MethodNode use = out.methods.stream().filter(m -> m.name.equals("use")).findFirst().orElseThrow();
        Map<String, String> calls = new java.util.LinkedHashMap<>();
        for (AbstractInsnNode insn : use.instructions) {
            if (insn instanceof MethodInsnNode call) calls.put(call.name, call.owner + call.desc);
        }
        assertEquals(ITEM + "()L" + ABSTRACT + ";", calls.get("getBoat"), "the caller names the new descriptor");
        assertEquals(ABSTRACT + "(F)V", calls.get("setYRot"), "an inherited call on the result goes through AbstractBoat");
    }

    @Test
    @DisplayName("a method that only spawns a chest boat and returns a plain Boat, or that a method handle names, keeps returning Boat")
    void spawnedOrReferencedReturnsStay() {
        ClassResourceInspector.setOfflineHost(host());
        byte[] chest = classOf(MOD_CHEST, CHEST);
        try (var scope = RetromodTransformer.getInstance().pushJarClassBytesProvider(name -> name.equals(MOD_CHEST) ? chest : null)) {
            ClassNode spawned = new ClassNode();
            new ClassReader(LegacyBoatReceiverAdapter.apply(spawnsButReturnsArgument())).accept(spawned, 0);
            assertEquals("(L" + BOAT + ";)L" + BOAT + ";", method(spawned, "pick").desc,
                    "the chest boat never reaches the return, so callers may still expect a Boat");

            ClassNode referenced = new ClassNode();
            new ClassReader(LegacyBoatReceiverAdapter.apply(referencedByHandle())).accept(referenced, 0);
            assertEquals("()L" + BOAT + ";", method(referenced, "getBoat").desc,
                    "a method handle would keep the old descriptor, so the method is left as it was");
        }
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow();
    }

    /** {@code private Boat pick(Boat plain) { new DDChestBoat(); return plain; }}. */
    private static byte[] spawnsButReturnsArgument() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V21, ACC_PUBLIC | ACC_SUPER, ITEM, null, "java/lang/Object", null);
        MethodVisitor pick = cw.visitMethod(ACC_PRIVATE, "pick", "(L" + BOAT + ";)L" + BOAT + ";", null, null);
        pick.visitCode();
        pick.visitTypeInsn(NEW, MOD_CHEST);
        pick.visitInsn(DUP);
        pick.visitMethodInsn(INVOKESPECIAL, MOD_CHEST, "<init>", "()V", false);
        pick.visitInsn(POP);
        pick.visitVarInsn(ALOAD, 1);
        pick.visitInsn(ARETURN);
        pick.visitMaxs(0, 0);
        pick.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** The boat item, plus {@code Supplier s = this::getBoat}. */
    private static byte[] referencedByHandle() {
        ClassNode node = new ClassNode();
        new ClassReader(boatItem()).accept(node, 0);
        MethodNode use = method(node, "use");
        org.objectweb.asm.tree.InsnList ref = new org.objectweb.asm.tree.InsnList();
        ref.add(new org.objectweb.asm.tree.LdcInsnNode(new org.objectweb.asm.Handle(H_INVOKESPECIAL, ITEM, "getBoat", "()L" + BOAT + ";", false)));
        ref.add(new org.objectweb.asm.tree.InsnNode(POP));
        use.instructions.insert(ref);
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(cw);
        return cw.toByteArray();
    }

    @Test
    @DisplayName("a method that only builds plain boats keeps returning Boat")
    void plainBoatReturnStays() {
        ClassResourceInspector.setOfflineHost(host());
        assertFalse(LegacyBoatReceiverAdapter.boatButNotBoat(BOAT, hostBoat()));
        assertTrue(LegacyBoatReceiverAdapter.boatButNotBoat(CHEST, hostBoat()));
    }

    private static ClassNode hostBoat() {
        return LegacyBoatReceiverAdapter.hostBoat();
    }

    /** {@code class DDBoatItem { Boat getBoat() { return new DDChestBoat(); } void use() { getBoat().setYRot(0f); } }}. */
    private static byte[] boatItem() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V21, ACC_PUBLIC | ACC_SUPER, ITEM, null, "java/lang/Object", null);
        MethodVisitor get = cw.visitMethod(ACC_PRIVATE, "getBoat", "()L" + BOAT + ";", null, null);
        get.visitCode();
        get.visitTypeInsn(NEW, MOD_CHEST);
        get.visitInsn(DUP);
        get.visitMethodInsn(INVOKESPECIAL, MOD_CHEST, "<init>", "()V", false);
        get.visitInsn(ARETURN);
        get.visitMaxs(0, 0);
        get.visitEnd();
        MethodVisitor use = cw.visitMethod(ACC_PUBLIC, "use", "()V", null, null);
        use.visitCode();
        use.visitVarInsn(ALOAD, 0);
        use.visitMethodInsn(INVOKEVIRTUAL, ITEM, "getBoat", "()L" + BOAT + ";", false);
        use.visitInsn(FCONST_0);
        use.visitMethodInsn(INVOKEVIRTUAL, BOAT, "setYRot", "(F)V", false);
        use.visitInsn(RETURN);
        use.visitMaxs(0, 0);
        use.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] classOf(String name, String superName) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(V21, ACC_PUBLIC | ACC_SUPER, name, null, superName, null);
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** Entity with a public setYRot, AbstractBoat on it, and Boat and ChestBoat each on AbstractBoat. */
    private static ClassLoader host() {
        ClassWriter entity = new ClassWriter(0);
        entity.visit(V21, ACC_PUBLIC | ACC_SUPER | ACC_ABSTRACT, ENTITY, null, "java/lang/Object", null);
        entity.visitMethod(ACC_PUBLIC, "setYRot", "(F)V", null, null).visitEnd();
        entity.visitEnd();
        Map<String, byte[]> classes = Map.of(ENTITY, entity.toByteArray(), ABSTRACT, classOf(ABSTRACT, ENTITY),
                BOAT, classOf(BOAT, ABSTRACT), CHEST, classOf(CHEST, ABSTRACT));
        return new ClassLoader(null) {
            @Override
            public InputStream getResourceAsStream(String resource) {
                byte[] bytes = classes.get(resource.replace(".class", ""));
                return bytes == null ? null : new ByteArrayInputStream(bytes);
            }
        };
    }
}
