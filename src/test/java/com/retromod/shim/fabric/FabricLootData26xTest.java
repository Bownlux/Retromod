/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.fabric;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.mapping.IntermediaryToMojangMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** A Fabric mod built before 1.20.5 that asks the server for its loot data reaches the rebuilt LootDataManager on 26.x. */
class FabricLootData26xTest {

    private static final String DATA = "com/retromod/legacyapi/minecraft/world/level/storage/loot/LegacyLootData";
    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    void getLootDataByItsIntermediaryIdReachesTheStandInOn26_3And26_4() {
        for (String host : new String[] {"26.3", "26.4"}) {
            List<String> refs = refs(transform(host));
            assertTrue(refs.contains(DATA + ".of(Lnet/minecraft/server/MinecraftServer;)L" + DATA + ";"),
                    "method_3857 was getLootData, which 1.20.5 removed, on " + host + ": " + refs);
            assertTrue(refs.stream().noneMatch(ref -> ref.contains("method_3857")), "the id must not survive on " + host + ": " + refs);
        }
    }

    @Test
    void aTableReadByThePre1_20NameResolvesOnTheStandIn() {
        for (String host : new String[] {"26.3", "26.4"}) {
            RetromodTransformer t = registered(host);
            List<String> refs = refs(t.transformClass(oldTablesRead(), "probe/OldTables"));
            String get = DATA + ".get(Lnet/minecraft/resources/Identifier;)Lnet/minecraft/world/level/storage/loot/LootTable;";
            assertTrue(refs.contains(get), "1.16.5 to 1.19.2 read a table with LootTables.get, intermediary method_367, on "
                    + host + ": " + refs);
            ClassNode standIn = new ClassNode();
            new ClassReader(t.getSyntheticClasses().get(DATA)).accept(standIn, 0);
            for (String ref : refs) {
                if (!ref.startsWith(DATA + ".")) continue;
                String member = ref.substring(DATA.length() + 1);
                assertTrue(standIn.methods.stream().anyMatch(m -> member.equals(m.name + m.desc)),
                        "the stand-in every mod carries must have " + member + " on " + host);
            }
        }
    }

    @Test
    void aHostWithIntermediaryNamesGetsNoMojangNamedStandIn() {
        RetromodVersion.TARGET_MC_VERSION = "1.21.1";
        RetromodTransformer t = RetromodTransformer.getInstance();
        t.clearRedirectsForTesting();
        new Fabric_1_20_4_to_1_20_5().registerRedirects(t);
        assertTrue(t.getSyntheticClasses().get(DATA) == null, "an intermediary host keeps the mod's own names");
    }

    private static byte[] transform(String host) {
        return registered(host).transformClass(oldLootCall(), "probe/OldLoot");
    }

    private static RetromodTransformer registered(String host) {
        RetromodVersion.TARGET_MC_VERSION = host;
        RetromodTransformer t = RetromodTransformer.getInstance();
        t.clearRedirectsForTesting();
        IntermediaryToMojangMapper.applyTo(t);
        new Fabric_1_20_4_to_1_20_5().registerRedirects(t);
        return t;
    }

    // What Collective 1.16.5 to 1.19.2 and Supplementaries 1.19.2 do: server.getLootTables().get(id), both by intermediary id.
    private static byte[] oldTablesRead() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "probe/OldTables", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "table",
                "(Lnet/minecraft/server/MinecraftServer;Lnet/minecraft/class_2960;)Lnet/minecraft/class_52;", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "net/minecraft/server/MinecraftServer", "method_3857",
                "()Lnet/minecraft/class_60;", false);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "net/minecraft/class_60", "method_367",
                "(Lnet/minecraft/class_2960;)Lnet/minecraft/class_52;", false);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    // What Collective and Lootr built for 1.20.1 do: server.getLootData() by its intermediary id.
    private static byte[] oldLootCall() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "probe/OldLoot", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "data",
                "(Lnet/minecraft/server/MinecraftServer;)Ljava/lang/Object;", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "net/minecraft/server/MinecraftServer", "method_3857",
                "()Lnet/minecraft/class_60;", false);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static List<String> refs(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        List<String> refs = new ArrayList<>();
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call) refs.add(call.owner + "." + call.name + call.desc);
            }
        }
        return refs;
    }
}
