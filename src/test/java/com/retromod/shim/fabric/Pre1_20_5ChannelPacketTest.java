/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.fabric;

import com.retromod.core.RetromodTransformer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** Cardinal Components 5 builds its sync packets with 1.20.4's createS2CPacket, which a 1.21.1 Fabric host lacks (#443). */
class Pre1_20_5ChannelPacketTest {

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();

    @AfterEach
    void clear() {
        transformer.clearRedirectsForTesting();
    }

    @Test
    @DisplayName("the channel packet call links to a helper that builds none, which the caller's null check skips")
    void channelPacketLinksAndBuildsNone() throws Exception {
        transformer.clearRedirectsForTesting();
        Pre1_20_5ServerNetworkingBridge.registerRedirects(transformer);

        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, "cca/Sync", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "packet",
                "(Lnet/minecraft/class_2960;Lnet/minecraft/class_2540;)Ljava/lang/Object;", null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitVarInsn(ALOAD, 1);
        mv.visitMethodInsn(INVOKESTATIC, Pre1_20_5ServerNetworkingBridge.SERVER_NETWORKING, "createS2CPacket",
                Pre1_20_5ServerNetworkingBridge.OLD_CREATE, false);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();

        ClassNode out = new ClassNode();
        new ClassReader(transformer.transformClass(cw.toByteArray(), "cca/Sync")).accept(out, 0);
        MethodInsnNode call = (MethodInsnNode) java.util.Arrays.stream(out.methods.stream()
                .filter(m -> m.name.equals("packet")).findFirst().orElseThrow().instructions.toArray())
                .filter(i -> i instanceof MethodInsnNode).findFirst().orElseThrow();
        assertEquals(Pre1_20_5ServerNetworkingBridge.PACKETS, call.owner);
        assertEquals(Pre1_20_5ServerNetworkingBridge.OLD_CREATE, call.desc, "the caller keeps its Packet type");

        ClassNode helper = new ClassNode();
        new ClassReader(Pre1_20_5ServerNetworkingBridge.generatePackets()).accept(helper, 0);
        for (MethodNode m : helper.methods) new Analyzer<>(new BasicVerifier()).analyze(helper.name, m);
        assertTrue(java.util.Arrays.stream(helper.methods.get(0).instructions.toArray())
                .anyMatch(i -> i instanceof MethodInsnNode m && m.name.equals("dropServerPacket")),
                "the buffer is released and the channel reported once");
    }
}
