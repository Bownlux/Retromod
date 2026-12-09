/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import com.retromod.shim.common.Mc26_3To26_4CoreMoves;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Retromod's own embedded classes take the redirects a newer host's shim registers for host code. */
class HostCodeRewriterTest {

    private static final String SYNTHETIC = "com/retromod/generated/HostCodeProbe";
    private static final String HELPER = "com/retromod/generated/HostCodeHelper";
    private static final String BLOCK_ENTITY = "net/minecraft/world/level/block/entity/BlockEntity";
    private static final String OLD_PROVIDER = "Lnet/minecraft/core/HolderLookup$Provider;";
    private static final String NEW_PROVIDER = "Lnet/minecraft/core/HolderGetter$Provider;";
    private static final String TAG = "Lnet/minecraft/nbt/CompoundTag;";

    @AfterEach
    void clear() {
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    private static RetromodTransformer fresh() {
        RetromodTransformer t = RetromodTransformer.getInstance();
        t.clearRedirectsForTesting();
        return t;
    }

    /** A class with one static method whose body {@code body} writes, ending in the given return opcode. */
    private static byte[] probe(String name, String desc, Consumer<MethodVisitor> body) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, name, null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "run", desc, null, null);
        mv.visitCode();
        body.accept(mv);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] updateTagCaller(String name) {
        return probe(name, "(L" + BLOCK_ENTITY + ";" + OLD_PROVIDER + ")" + TAG, mv -> {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, BLOCK_ENTITY, "getUpdateTag", "(" + OLD_PROVIDER + ")" + TAG, false);
            mv.visitInsn(Opcodes.ARETURN);
        });
    }

    private static List<AbstractInsnNode> code(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        List<AbstractInsnNode> insns = new ArrayList<>();
        for (MethodNode method : node.methods) {
            if (!method.name.equals("run")) continue;
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (insn.getOpcode() >= 0) insns.add(insn);
            }
        }
        return insns;
    }

    private static MethodInsnNode firstCall(byte[] bytes) {
        for (AbstractInsnNode insn : code(bytes)) {
            if (insn instanceof MethodInsnNode call) return call;
        }
        throw new AssertionError("no call in the probe");
    }

    @Test
    void aRedirectRegisteredForHostCodeRewritesAnEmbeddedClass() {
        RetromodTransformer t = fresh();
        t.registerSyntheticClass(SYNTHETIC, updateTagCaller(SYNTHETIC));
        String oldDesc = "(" + OLD_PROVIDER + ")" + TAG;
        t.registerAlsoForHostCode(() -> t.registerMethodRedirect(BLOCK_ENTITY, "getUpdateTag", oldDesc,
                BLOCK_ENTITY, "getUpdateTag", "(" + NEW_PROVIDER + ")" + TAG));

        MethodInsnNode call = firstCall(t.getSyntheticClassesForHost().get(SYNTHETIC));
        assertEquals("(" + NEW_PROVIDER + ")" + TAG, call.desc, "the embedded copy calls the 26.4 shape");
        assertEquals(Opcodes.INVOKEVIRTUAL, call.getOpcode());
        assertEquals(oldDesc, firstCall(t.getSyntheticClasses().get(SYNTHETIC)).desc,
                "the registered bytes stay as compiled");
    }

    @Test
    void aRedirectRegisteredOutsideTheWindowLeavesEmbeddedClassesAlone() {
        RetromodTransformer t = fresh();
        byte[] original = updateTagCaller(SYNTHETIC);
        t.registerSyntheticClass(SYNTHETIC, original);
        t.registerMethodRedirect(BLOCK_ENTITY, "getUpdateTag", "(" + OLD_PROVIDER + ")" + TAG,
                BLOCK_ENTITY, "getUpdateTag", "(" + NEW_PROVIDER + ")" + TAG);

        assertArrayEquals(t.getSyntheticClasses().get(SYNTHETIC), t.getSyntheticClassesForHost().get(SYNTHETIC),
                "an older host's redirect is written for mods, not for Retromod's own classes");
    }

    @Test
    void anInstanceCallToAStaticHelperPassesTheReceiverAndCastsTheResultBack() {
        RetromodTransformer t = fresh();
        String owner = "net/minecraft/client/multiplayer/ClientPacketListener";
        String oldType = "net/minecraft/client/multiplayer/ClientSuggestionProvider";
        byte[] caller = probe(SYNTHETIC, "(L" + owner + ";)Ljava/lang/Object;", mv -> {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, owner, "getSuggestionsProvider", "()L" + oldType + ";", false);
            mv.visitInsn(Opcodes.ARETURN);
        });
        t.registerSyntheticClass(SYNTHETIC, caller);
        t.registerAlsoForHostCode(() -> t.registerMethodRedirect(owner, "getSuggestionsProvider", "()L" + oldType + ";",
                HELPER, "suggestions", "(L" + owner + ";)Ljava/lang/Object;", true));

        List<AbstractInsnNode> insns = code(t.getSyntheticClassesForHost().get(SYNTHETIC));
        MethodInsnNode call = (MethodInsnNode) insns.get(1);
        assertEquals(Opcodes.INVOKESTATIC, call.getOpcode());
        assertEquals(HELPER, call.owner);
        assertTrue(insns.get(2) instanceof TypeInsnNode cast && cast.desc.equals(oldType),
                "the old code still sees the old return class");
    }

    @Test
    void anUncastRedirectLeavesTheNewReturnType() {
        RetromodTransformer t = fresh();
        String owner = "net/minecraft/commands/arguments/EntityArgument";
        String oldDesc = "()L" + owner + ";";
        String newDesc = "()Lcom/mojang/brigadier/arguments/ArgumentType;";
        t.registerSyntheticClass(SYNTHETIC, probe(SYNTHETIC, "()Ljava/lang/Object;", mv -> {
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, owner, "player", oldDesc, false);
            mv.visitInsn(Opcodes.ARETURN);
        }));
        t.registerAlsoForHostCode(() -> t.registerUncastReturnRedirect(owner, "player", oldDesc, newDesc));

        List<AbstractInsnNode> insns = code(t.getSyntheticClassesForHost().get(SYNTHETIC));
        assertEquals(newDesc, ((MethodInsnNode) insns.get(0)).desc);
        assertFalse(insns.stream().anyMatch(insn -> insn instanceof TypeInsnNode), "no cast back to the factory's old class");
    }

    @Test
    void aRedirectHelperKeepsItsOwnCallToTheOldShape() {
        RetromodTransformer t = fresh();
        String owner = "net/minecraft/client/gui/components/CycleButton$Builder";
        String oldDesc = "(Ljava/util/Collection;)L" + owner + ";";
        t.registerSyntheticClass(HELPER, probe(HELPER, "(L" + owner + ";Ljava/util/Collection;)L" + owner + ";", mv -> {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, owner, "withValues", oldDesc, false);
            mv.visitInsn(Opcodes.ARETURN);
        }));
        t.registerAlsoForHostCode(() -> t.registerMethodRedirect(owner, "withValues", oldDesc, HELPER, "run",
                "(L" + owner + ";Ljava/util/Collection;)L" + owner + ";", true));

        assertEquals(oldDesc, firstCall(t.getSyntheticClassesForHost().get(HELPER)).desc,
                "a helper rewritten onto itself would recurse forever");
    }

    @Test
    void aStandInStaticFieldIsReadThroughItsGetter() {
        RetromodTransformer t = fresh();
        String owner = "net/minecraft/client/renderer/RenderPipelines";
        String pipeline = "Lcom/mojang/blaze3d/pipeline/RenderPipeline;";
        t.registerSyntheticClass(SYNTHETIC, probe(SYNTHETIC, "()Ljava/lang/Object;", mv -> {
            mv.visitFieldInsn(Opcodes.GETSTATIC, owner, "GUI_TEXTURED", pipeline);
            mv.visitInsn(Opcodes.ARETURN);
        }));
        t.registerAlsoForHostCode(() -> t.registerStandInStaticFieldBridge(owner, "GUI_TEXTURED", HELPER,
                "guiTextured", "()" + pipeline));

        List<AbstractInsnNode> insns = code(t.getSyntheticClassesForHost().get(SYNTHETIC));
        assertFalse(insns.stream().anyMatch(insn -> insn instanceof FieldInsnNode), "the removed field is not read");
        MethodInsnNode getter = (MethodInsnNode) insns.get(0);
        assertEquals(HELPER, getter.owner);
        assertEquals("guiTextured", getter.name);
    }

    @Test
    void the264ShimWidensTheProviderInRetromodsOwnClasses() {
        RetromodTransformer t = fresh();
        Mc26_3To26_4CoreMoves.register(t);
        t.registerSyntheticClass(SYNTHETIC, updateTagCaller(SYNTHETIC));

        assertEquals("(" + NEW_PROVIDER + ")" + TAG, firstCall(t.getSyntheticClassesForHost().get(SYNTHETIC)).desc);
    }

    @Test
    void aRewrittenClassIsCachedUntilItsBytesChange() {
        RetromodTransformer t = fresh();
        Mc26_3To26_4CoreMoves.register(t);
        t.registerSyntheticClass(SYNTHETIC, updateTagCaller(SYNTHETIC));
        byte[] first = t.getSyntheticClassesForHost().get(SYNTHETIC);
        assertTrue(first == t.getSyntheticClassesForHost().get(SYNTHETIC), "one rewrite per registration");

        t.registerSyntheticClass(SYNTHETIC, probe(SYNTHETIC, "()V", mv -> mv.visitInsn(Opcodes.RETURN)));
        assertFalse(first == t.getSyntheticClassesForHost().get(SYNTHETIC), "a re-registered class is rewritten again");
    }
}
