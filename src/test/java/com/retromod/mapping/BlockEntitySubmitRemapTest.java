/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mapping;

import com.retromod.core.RetromodTransformer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A 1.21.9 to 1.21.11 Fabric block entity renderer declares the state-taking draw under the id that older renderers
 * used for render. 26.x calls it submit, so the renderer's own draw must take that name, as Decocraft 3.0.9's animated
 * furniture renderer needs (#448), while an older renderer's draw keeps render for the old renderer adapter.
 */
class BlockEntitySubmitRemapTest {

    /** class_11954 = BlockEntityRenderState, class_4587 = PoseStack, class_11659 = SubmitNodeCollector, class_12075 = CameraRenderState. */
    private static final String STATE_DRAW =
            "(Lnet/minecraft/class_11954;Lnet/minecraft/class_4587;Lnet/minecraft/class_11659;Lnet/minecraft/class_12075;)V";
    /** class_2586 = BlockEntity, class_4597 = MultiBufferSource: the 1.21.4 and older draw. */
    private static final String OLD_DRAW = "(Lnet/minecraft/class_2586;FLnet/minecraft/class_4587;Lnet/minecraft/class_4597;II)V";

    private RetromodTransformer transformer;

    @BeforeEach
    void setUp() {
        transformer = RetromodTransformer.getInstance();
        transformer.clearRedirectsForTesting();
    }

    @AfterEach
    void tearDown() {
        transformer.clearRedirectsForTesting();
    }

    @Test
    @DisplayName("the state-taking method_3569 becomes submit and the older draw stays render")
    void stateDrawBecomesSubmit() {
        assertTrue(IntermediaryToMojangMapper.applyTo(transformer) > 0, "the bundled intermediary table must load");

        ClassNode out = new ClassNode();
        new ClassReader(transformer.transformClass(renderer(), "test/render/Furniture")).accept(out, 0);
        Set<String> names = new HashSet<>();
        for (MethodNode method : out.methods) names.add(method.name + method.desc);

        assertTrue(names.contains("submit(Lnet/minecraft/client/renderer/blockentity/state/BlockEntityRenderState;"
                + "Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;"
                + "Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V"),
                "26.x calls submit, so a renderer whose draw kept render failed with AbstractMethodError: " + names);
        assertTrue(names.stream().anyMatch(n -> n.startsWith("render(Lnet/minecraft/world/level/block/entity/BlockEntity;F")),
                "the older draw keeps render, which the old renderer adapter reads: " + names);
        assertTrue(names.stream().noneMatch(n -> n.startsWith("method_3569")), names.toString());
    }

    @Test
    @DisplayName("a typed override in a ChestRenderer subclass and its super call become submit")
    void typedOverrideOfAVanillaRendererBecomesSubmit() {
        assertTrue(IntermediaryToMojangMapper.applyTo(transformer) > 0, "the bundled intermediary table must load");

        ClassNode out = new ClassNode();
        new ClassReader(transformer.transformClass(chestSubclass(), "test/render/MyChest")).accept(out, 0);
        String typed = "(Lnet/minecraft/client/renderer/blockentity/state/ChestRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;"
                + "Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V";
        MethodNode draw = out.methods.stream().filter(m -> m.desc.equals(typed)).findFirst()
                .orElseThrow(() -> new AssertionError("the typed draw is missing"));

        assertEquals("submit", draw.name, "a subclass of a vanilla renderer has no erased bridge, so its own draw must be submit");
        String superCall = java.util.Arrays.stream(draw.instructions.toArray())
                .filter(insn -> insn instanceof org.objectweb.asm.tree.MethodInsnNode)
                .map(insn -> ((org.objectweb.asm.tree.MethodInsnNode) insn).owner + "." + ((org.objectweb.asm.tree.MethodInsnNode) insn).name)
                .findFirst().orElse("");
        assertEquals("net/minecraft/client/renderer/blockentity/ChestRenderer.submit", superCall,
                "the super call must reach the host's submit");
    }

    /** {@code class MyChest extends ChestRenderer { void method_3569(ChestRenderState, ...) { super.method_3569(...); } }} */
    private static byte[] chestSubclass() {
        String typed = "(Lnet/minecraft/class_11959;Lnet/minecraft/class_4587;Lnet/minecraft/class_11659;Lnet/minecraft/class_12075;)V";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "test/render/MyChest", null, "net/minecraft/class_826", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "method_3569", typed, null, null);
        mv.visitCode();
        for (int slot = 0; slot <= 4; slot++) mv.visitVarInsn(Opcodes.ALOAD, slot);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "net/minecraft/class_826", "method_3569", typed, false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] renderer() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "test/render/Furniture", null, "java/lang/Object",
                new String[]{"net/minecraft/class_827"});
        for (String desc : new String[]{STATE_DRAW, OLD_DRAW}) {
            MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "method_3569", desc, null, null);
            mv.visitCode();
            mv.visitInsn(Opcodes.RETURN);
            mv.visitMaxs(0, 8);
            mv.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }
}
