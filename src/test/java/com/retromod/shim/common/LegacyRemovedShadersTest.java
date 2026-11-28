/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** A 1.20.1 mod's core shader getters and position_color_tex format on 1.21.1, 1.20.6 and 1.21.11 shaped hosts. */
class LegacyRemovedShadersTest {

    private static final String GAME_RENDERER = LegacyRenderAccessBridge.GAME_RENDERER;
    private static final String SHADER = LegacyRenderAccessBridge.SHADER_INSTANCE;
    private static final String FORMATS = LegacyRenderAccessBridge.DEFAULT_FORMAT;
    private static final String FORMAT = LegacyRenderAccessBridge.VERTEX_FORMAT;
    private static final String MOD = "mod/SkyDisc";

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
    @DisplayName("1.21.1: the removed getters, also as a setShader method reference, and the format go to what the host keeps for the same data")
    void renamedOn1211() {
        LegacyRenderAccessBridge.registerRemovedCoreShaders(transformer, host(true, List.of("getPositionTexColorShader",
                "getRendertypeCloudsShader", "getRendertypeTranslucentShader"), List.of("POSITION_TEX_COLOR")));
        List<String> refs = refs(transformer.transformClass(oldMod(), MOD));
        assertEquals(List.of(GAME_RENDERER + ".getPositionTexColorShader" + SHADER, GAME_RENDERER + ".getRendertypeCloudsShader" + SHADER,
                GAME_RENDERER + ".getRendertypeTranslucentShader" + SHADER, "handle " + GAME_RENDERER + ".getPositionTexColorShader" + SHADER,
                FORMATS + ".POSITION_TEX_COLOR"), refs);
    }

    @Test
    @DisplayName("1.20.6 builders write in call order, so nothing is renamed there; a host that still has the getters keeps them")
    void untouchedOnOlderHosts() {
        List<String> original = refs(oldMod());
        LegacyRenderAccessBridge.registerRemovedCoreShaders(transformer, host(false, List.of("getPositionTexColorShader"), List.of("POSITION_TEX_COLOR")));
        assertEquals(original, refs(transformer.transformClass(oldMod(), MOD)));

        transformer.clearRedirectsForTesting();
        LegacyRenderAccessBridge.registerRemovedCoreShaders(transformer, host(true, List.of("getPositionColorTexShader", "getPositionTexColorShader"),
                List.of("POSITION_COLOR_TEX", "POSITION_TEX_COLOR")));
        assertEquals(original, refs(transformer.transformClass(oldMod(), MOD)));
    }

    @Test
    @DisplayName("1.21.11 has no shader getters, so each old getter answers null and the format still moves")
    void nullGettersOn12111() {
        Function<String, ClassNode> host = host(true, List.of(), List.of("POSITION_TEX_COLOR"));
        LegacyRenderAccessBridge.registerRemovedCoreShaders(transformer, host);
        LegacyRenderAccessBridge.registerRemovedShaderGetters(transformer, host);
        List<String> refs = refs(transformer.transformClass(oldMod(), MOD));
        String none = LegacyRenderAccessBridge.SHADERS + ".none()Ljava/lang/Object;";
        assertEquals(List.of(none, none, none, "handle " + none, FORMATS + ".POSITION_TEX_COLOR"), refs);
    }

    /** A host whose GameRenderer has {@code getters}, whose format class has {@code formats}, and whose builder is 1.21's when {@code byElement}. */
    private static Function<String, ClassNode> host(boolean byElement, List<String> getters, List<String> formats) {
        ClassNode gameRenderer = new ClassNode();
        gameRenderer.name = GAME_RENDERER;
        for (String getter : getters) gameRenderer.methods.add(new MethodNode(ACC_PUBLIC | ACC_STATIC, getter, SHADER, null, null));
        ClassNode builder = new ClassNode();
        builder.name = LegacyRenderAccessBridge.BUFFER_BUILDER;
        if (byElement) builder.methods.add(new MethodNode(ACC_PUBLIC, "setColor", "(IIII)Lcom/mojang/blaze3d/vertex/VertexConsumer;", null, null));
        ClassNode formatClass = new ClassNode();
        formatClass.name = FORMATS;
        for (String format : formats) formatClass.fields.add(new FieldNode(ACC_PUBLIC | ACC_STATIC | ACC_FINAL, format, FORMAT, null, null));
        Map<String, ClassNode> classes = Map.of(GAME_RENDERER, gameRenderer, builder.name, builder, FORMATS, formatClass);
        return classes::get;
    }

    /** Penumbra Phantasm's sky disc: the old getters, one as a setShader method reference, and the old format. */
    private static byte[] oldMod() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, MOD, null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "build", "()V", null, null);
        mv.visitCode();
        for (String getter : List.of("getPositionColorTexShader", "getPositionTexColorNormalShader", "getRendertypeTranslucentNoCrumblingShader")) {
            mv.visitMethodInsn(INVOKESTATIC, GAME_RENDERER, getter, SHADER, false);
            mv.visitInsn(POP);
        }
        Handle metafactory = new Handle(H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory",
                "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodType;"
                        + "Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/CallSite;", false);
        mv.visitInvokeDynamicInsn("get", "()Ljava/util/function/Supplier;", metafactory, Type.getType("()Ljava/lang/Object;"),
                new Handle(H_INVOKESTATIC, GAME_RENDERER, "getPositionColorTexShader", SHADER, false), Type.getType(SHADER));
        mv.visitInsn(POP);
        mv.visitFieldInsn(GETSTATIC, FORMATS, "POSITION_COLOR_TEX", FORMAT);
        mv.visitInsn(POP);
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
                if (insn instanceof InvokeDynamicInsnNode indy && indy.bsmArgs[1] instanceof Handle handle) {
                    refs.add("handle " + handle.getOwner() + "." + handle.getName() + handle.getDesc());
                }
            }
        }
        return refs;
    }
}
