/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.shim.neoforge.LegacyNeoForgeEventDrift;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** A 1.20.1 mod's debug switch, sprite coordinates, edit box tick and level stage partial tick on a 1.21.1 shaped host. */
class LegacyOlderClientCallsTest {

    private static final String OPTIONS = Legacy1201MemberBridge.OPTIONS;
    private static final String MINECRAFT = Legacy1201MemberBridge.MINECRAFT;
    private static final String SPRITE = Legacy1201MemberBridge.SPRITE;
    private static final String EDIT_BOX = Legacy1201MemberBridge.EDIT_BOX;
    private static final String OVERLAY = "net/minecraft/client/gui/components/DebugScreenOverlay";
    private static final String STAGE = "net/neoforged/neoforge/client/event/RenderLevelStageEvent";
    private static final String MOD = "mod/Hud";

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;
    private final RetromodTransformer transformer = RetromodTransformer.getInstance();

    @BeforeEach
    void clear() {
        transformer.clearRedirectsForTesting();
    }

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        transformer.clearRedirectsForTesting();
    }

    @Test
    @DisplayName("1.21.1: the debug switch reads the debug overlay, and the sprite, edit box and Realms calls go to the 1.20.1 helpers")
    void olderClientCalls() {
        RetromodVersion.TARGET_MC_VERSION = "1.21.1";
        Legacy1201MemberBridge.registerOlderClient(transformer, host());
        List<String> refs = refs(transformer.transformClass(oldMod(), MOD));
        String members = Legacy1201MemberBridge.CLIENT_MEMBERS;
        assertEquals(List.of(Legacy1201MemberBridge.DEBUG_OVERLAY + ".renderDebug(L" + OPTIONS + ";)Z", members + ".getU(L" + SPRITE + ";D)F",
                members + ".tick(Ljava/lang/Object;)V", members + ".isConnectedToRealms(L" + MINECRAFT + ";)Z"), refs);
        assertTrue(transformer.getSyntheticClasses().containsKey(Legacy1201MemberBridge.DEBUG_OVERLAY));
    }

    @Test
    @DisplayName("26.1 and newer keep the 26.x answers, so the older registration leaves the calls alone")
    void newerTargetsAreLeftToTheOtherBridge() {
        RetromodVersion.TARGET_MC_VERSION = "26.1";
        Legacy1201MemberBridge.registerOlderClient(transformer, host());
        assertTrue(transformer.getMethodRedirects().isEmpty());
    }

    @Test
    @DisplayName("The level stage event's float partial tick reads the delta tracker on NeoForge 1.21 to 1.21.10, offline by target")
    void stagePartialTick() {
        RetromodVersion.TARGET_MC_VERSION = "1.21.1";
        LegacyNeoForgeEventDrift.registerGuiReads(transformer);
        assertEquals(List.of("com/retromod/legacyapi/neoforge/client/event/LegacyRenderStageReads.partialTick(L" + STAGE + ";)F"),
                refs(transformer.transformClass(stageRead(), "mod/Stage")));

        transformer.clearRedirectsForTesting();
        RetromodVersion.TARGET_MC_VERSION = "1.21.11";
        LegacyNeoForgeEventDrift.registerGuiReads(transformer);
        assertEquals(List.of(STAGE + ".getPartialTick()F"), refs(transformer.transformClass(stageRead(), "mod/Stage")),
                "1.21.11 builds the stage event from the render state, which another bridge handles");
    }

    /** A 1.21.1 shaped host for these calls. */
    private static Function<String, ClassNode> host() {
        Map<String, ClassNode> classes = new HashMap<>();
        classes.put("net/minecraft/world/entity/Entity", node("net/minecraft/world/entity/Entity"));
        classes.put(OPTIONS, node(OPTIONS));
        ClassNode minecraft = node(MINECRAFT);
        minecraft.methods.add(new MethodNode(ACC_PUBLIC | ACC_STATIC, "getInstance", "()L" + MINECRAFT + ";", null, null));
        minecraft.methods.add(new MethodNode(ACC_PUBLIC, "getDebugOverlay", "()L" + OVERLAY + ";", null, null));
        classes.put(MINECRAFT, minecraft);
        ClassNode overlay = node(OVERLAY);
        overlay.methods.add(new MethodNode(ACC_PUBLIC, "showDebugScreen", "()Z", null, null));
        overlay.methods.add(new MethodNode(ACC_PUBLIC, "toggleOverlay", "()V", null, null));
        classes.put(OVERLAY, overlay);
        ClassNode sprite = node(SPRITE);
        sprite.methods.add(new MethodNode(ACC_PUBLIC, "getU", "(F)F", null, null));
        sprite.methods.add(new MethodNode(ACC_PUBLIC, "getV", "(F)F", null, null));
        classes.put(SPRITE, sprite);
        classes.put(EDIT_BOX, node(EDIT_BOX));
        return classes::get;
    }

    private static ClassNode node(String name) {
        ClassNode node = new ClassNode();
        node.name = name;
        node.superName = "java/lang/Object";
        node.access = ACC_PUBLIC;
        return node;
    }

    private static byte[] oldMod() {
        return mod(MOD, mv -> {
            mv.visitInsn(ACONST_NULL);
            mv.visitFieldInsn(GETFIELD, OPTIONS, "renderDebug", "Z");
            mv.visitInsn(POP);
            mv.visitInsn(ACONST_NULL);
            mv.visitInsn(DCONST_1);
            mv.visitMethodInsn(INVOKEVIRTUAL, SPRITE, "getU", "(D)F", false);
            mv.visitInsn(POP);
            mv.visitInsn(ACONST_NULL);
            mv.visitMethodInsn(INVOKEVIRTUAL, EDIT_BOX, "tick", "()V", false);
            mv.visitInsn(ACONST_NULL);
            mv.visitMethodInsn(INVOKEVIRTUAL, MINECRAFT, "isConnectedToRealms", "()Z", false);
            mv.visitInsn(POP);
        });
    }

    private static byte[] stageRead() {
        return mod("mod/Stage", mv -> {
            mv.visitInsn(ACONST_NULL);
            mv.visitMethodInsn(INVOKEVIRTUAL, STAGE, "getPartialTick", "()F", false);
            mv.visitInsn(POP);
        });
    }

    private static byte[] mod(String name, java.util.function.Consumer<MethodVisitor> body) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, name, null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "run", "()V", null, null);
        mv.visitCode();
        body.accept(mv);
        mv.visitInsn(RETURN);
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
                if (insn instanceof FieldInsnNode field) refs.add(field.owner + "." + field.name);
            }
        }
        return refs;
    }
}
