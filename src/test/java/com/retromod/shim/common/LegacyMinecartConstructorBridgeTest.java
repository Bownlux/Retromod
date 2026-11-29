/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.shim.common.LegacyMinecartConstructorBridge.Names;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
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
import org.objectweb.asm.tree.analysis.BasicVerifier;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 1.21.2 left container minecarts with only a type-and-level constructor. Lootr builds its loot cart through the old
 * {@code (type, x, y, z, level)} one while a new chunk's entities load, so a world with a mineshaft cart crashed on 26.3.
 */
class LegacyMinecartConstructorBridgeTest {

    private static final Names MOJANG = LegacyMinecartConstructorBridge.MOJANG;
    private static final String CART = "mod/LootCart";

    private final String previousHost = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void reset() {
        RetromodVersion.TARGET_MC_VERSION = previousHost;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("an old loot cart is built by the type-and-level constructor and then placed where it was asked to be")
    void oldCartIsBuiltAndPlaced() throws Exception {
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        RetromodTransformer transformer = RetromodTransformer.getInstance();
        transformer.clearRedirectsForTesting();
        LegacyMinecartConstructorBridge.register(transformer);

        byte[] cart = transformer.transformClass(oldCart(MOJANG), CART);

        assertEquals(MOJANG.newDesc(), superCall(cart, MOJANG).desc);
        HostStubs stubs = new HostStubs().add(abstractCart(MOJANG)).add(container(MOJANG)).add(CART, cart);
        Object type = stubs.load(MOJANG.entityType()).getConstructor().newInstance();
        Object level = stubs.load(MOJANG.level()).getConstructor().newInstance();
        Class<?> cartClass = stubs.load(CART);
        Object built = cartClass.getConstructors()[0].newInstance(type, level, 1.5, 64.0, -2.25);
        Class<?> base = stubs.load(MOJANG.cart());
        assertSame(type, base.getField("type").get(built), "the type goes to the new constructor");
        assertSame(level, base.getField("level").get(built), "the level goes to the new constructor");
        assertEquals(1.5, base.getField("x").get(built));
        assertEquals(64.0, base.getField("y").get(built));
        assertEquals(-2.25, base.getField("z").get(built));
        assertEquals(7, cartClass.getField("marker").get(built), "the cart's own constructor body still runs after the super call");
        verifies(cart);
    }

    @Test
    @DisplayName("a host that still has the old constructor keeps the call, and a cart with no old call is returned as it was")
    void hostWithTheOldConstructorIsLeftAlone() {
        ClassNode kept = new ClassNode();
        kept.methods.add(new MethodNode(Opcodes.ACC_PROTECTED, "<init>", MOJANG.oldDesc(), null, null));
        kept.methods.add(new MethodNode(Opcodes.ACC_PROTECTED, "<init>", MOJANG.newDesc(), null, null));
        ClassNode reshaped = new ClassNode();
        reshaped.methods.add(new MethodNode(Opcodes.ACC_PROTECTED, "<init>", MOJANG.newDesc(), null, null));
        assertFalse(LegacyMinecartConstructorBridge.lostOldConstructor(kept, MOJANG));
        assertTrue(LegacyMinecartConstructorBridge.lostOldConstructor(reshaped, MOJANG));

        byte[] cart = oldCart(MOJANG);
        assertSame(cart, LegacyMinecartConstructorBridge.apply(cart, Set.of()), "without the host's change nothing runs");
        RetromodVersion.TARGET_MC_VERSION = "1.21.1";
        RetromodTransformer transformer = RetromodTransformer.getInstance();
        transformer.clearRedirectsForTesting();
        LegacyMinecartConstructorBridge.register(transformer);
        assertEquals(MOJANG.oldDesc(), superCall(transformer.transformClass(cart, CART), MOJANG).desc);
    }

    @Test
    @DisplayName("NeoForge, Forge and Fabric on 26.x register it from their 1.21.2 shims")
    void everyLoaderRegistersIt() {
        for (com.retromod.core.VersionShim shim : List.of(new com.retromod.shim.fabric.Fabric_1_21_1_to_1_21_2(),
                new com.retromod.shim.forge.Forge_1_21_1_to_1_21_2(),
                new com.retromod.shim.neoforge.NeoForge_1_21_1_to_1_21_2())) {
            RetromodVersion.TARGET_MC_VERSION = "26.3";
            RetromodTransformer transformer = RetromodTransformer.getInstance();
            transformer.clearRedirectsForTesting();
            shim.registerRedirects(transformer);

            byte[] cart = transformer.transformClass(oldCart(MOJANG), CART);

            assertEquals(MOJANG.newDesc(), superCall(cart, MOJANG).desc, shim.getShimName());
            assertTrue(calls(cart).contains(MOJANG.cart() + ".setInitialPos(DDD)V"), shim.getShimName() + ": " + calls(cart));
        }
    }

    @Test
    @DisplayName("NeoForge and Forge from 1.21.2 to 1.21.11 keep the carts one package up, and get the same rewrite there")
    void mojangNamesBefore26() {
        Names names = LegacyMinecartConstructorBridge.MOJANG_1212;
        RetromodVersion.TARGET_MC_VERSION = "1.21.11";
        RetromodTransformer transformer = RetromodTransformer.getInstance();
        transformer.clearRedirectsForTesting();
        new com.retromod.shim.neoforge.NeoForge_1_21_1_to_1_21_2().registerRedirects(transformer);

        byte[] cart = transformer.transformClass(oldCart(names), CART);

        assertEquals(names.newDesc(), superCall(cart, names).desc);
        assertTrue(calls(cart).contains(names.cart() + ".setInitialPos(DDD)V"), calls(cart).toString());
    }

    @Test
    @DisplayName("a Fabric host from 1.21.2 to 1.21.11 gets the same rewrite in intermediary names")
    void intermediaryForFabricBefore26() {
        Names intermediary = LegacyMinecartConstructorBridge.INTERMEDIARY;
        RetromodVersion.TARGET_MC_VERSION = "1.21.8";
        RetromodTransformer transformer = RetromodTransformer.getInstance();
        transformer.clearRedirectsForTesting();
        new com.retromod.shim.fabric.Fabric_1_21_1_to_1_21_2().registerRedirects(transformer);

        byte[] cart = transformer.transformClass(oldCart(intermediary), CART);

        assertEquals(intermediary.newDesc(), superCall(cart, intermediary).desc);
        assertTrue(calls(cart).contains("net/minecraft/class_1688.method_64275(DDD)V"), calls(cart).toString());
    }

    /** {@code LootCart(EntityType type, Level level, double x, double y, double z) { super(type, x, y, z, level); marker = 7; }} */
    private static byte[] oldCart(Names names) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES) {
            @Override
            protected String getCommonSuperClass(String first, String second) {
                return "java/lang/Object";
            }
        };
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, CART, null, names.container(), null);
        cw.visitField(Opcodes.ACC_PUBLIC, "marker", "I", null, null).visitEnd();
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>",
                "(L" + names.entityType() + ";L" + names.level() + ";DDD)V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitVarInsn(Opcodes.ALOAD, 1);
        init.visitVarInsn(Opcodes.DLOAD, 3);
        init.visitVarInsn(Opcodes.DLOAD, 5);
        init.visitVarInsn(Opcodes.DLOAD, 7);
        init.visitVarInsn(Opcodes.ALOAD, 2);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, names.container(), "<init>", names.oldDesc(), false);
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitIntInsn(Opcodes.BIPUSH, 7);
        init.visitFieldInsn(Opcodes.PUTFIELD, CART, "marker", "I");
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** An AbstractMinecart that records the type and level it was built with and the position it was placed at. */
    private static byte[] abstractCart(Names names) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, names.cart(), null, "java/lang/Object", null);
        for (String[] field : new String[][]{{"type", "Ljava/lang/Object;"}, {"level", "Ljava/lang/Object;"},
                {"x", "D"}, {"y", "D"}, {"z", "D"}}) {
            cw.visitField(Opcodes.ACC_PUBLIC, field[0], field[1], null, null).visitEnd();
        }
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PROTECTED, "<init>", names.newDesc(), null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitVarInsn(Opcodes.ALOAD, 1);
        init.visitFieldInsn(Opcodes.PUTFIELD, names.cart(), "type", "Ljava/lang/Object;");
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitVarInsn(Opcodes.ALOAD, 2);
        init.visitFieldInsn(Opcodes.PUTFIELD, names.cart(), "level", "Ljava/lang/Object;");
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        MethodVisitor place = cw.visitMethod(Opcodes.ACC_PUBLIC, names.setInitialPos(), "(DDD)V", null, null);
        place.visitCode();
        String[] axes = {"x", "y", "z"};
        for (int i = 0; i < 3; i++) {
            place.visitVarInsn(Opcodes.ALOAD, 0);
            place.visitVarInsn(Opcodes.DLOAD, 1 + 2 * i);
            place.visitFieldInsn(Opcodes.PUTFIELD, names.cart(), axes[i], "D");
        }
        place.visitInsn(Opcodes.RETURN);
        place.visitMaxs(0, 0);
        place.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** An AbstractMinecartContainer with only the 1.21.2 constructor. */
    private static byte[] container(Names names) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, names.container(), null, names.cart(), null);
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PROTECTED, "<init>", names.newDesc(), null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitVarInsn(Opcodes.ALOAD, 1);
        init.visitVarInsn(Opcodes.ALOAD, 2);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, names.cart(), "<init>", names.newDesc(), false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static MethodInsnNode superCall(byte[] classBytes, Names names) {
        for (MethodInsnNode call : methodCalls(classBytes)) {
            if (call.owner.equals(names.container()) && call.name.equals("<init>")) return call;
        }
        throw new AssertionError("no super call to " + names.container());
    }

    private static List<String> calls(byte[] classBytes) {
        List<String> calls = new ArrayList<>();
        for (MethodInsnNode call : methodCalls(classBytes)) calls.add(call.owner + "." + call.name + call.desc);
        return calls;
    }

    private static List<MethodInsnNode> methodCalls(byte[] classBytes) {
        ClassNode node = new ClassNode();
        new ClassReader(classBytes).accept(node, 0);
        List<MethodInsnNode> calls = new ArrayList<>();
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call) calls.add(call);
            }
        }
        return calls;
    }

    private static void verifies(byte[] classBytes) throws Exception {
        ClassNode node = new ClassNode();
        new ClassReader(classBytes).accept(node, 0);
        for (MethodNode method : node.methods) new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
    }
}
