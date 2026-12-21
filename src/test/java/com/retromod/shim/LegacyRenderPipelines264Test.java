/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.shim.common.Mc26_3To26_4CoreMoves;
import com.retromod.shim.common.RebuiltApiClasses;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.BasicVerifier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A 26.3 mod's render passes, compiled pipelines, pipeline constants and transparency sets reach the rebuilt 26.4 helpers. */
class LegacyRenderPipelines264Test {

    private static final String RENDERER = RebuiltApiClasses.ROOT + "minecraft/client/renderer/";
    private static final String PASSES = RENDERER + "LegacyRenderPasses";
    private static final String PIPELINES = RENDERER + "LegacyRenderPipelines";
    private static final String SNIPPETS = RENDERER + "LegacyPipelineSnippets";
    private static final String DESCRIPTORS = RENDERER + "LegacyRenderPassDescriptors";
    private static final String OIT_SET = RENDERER + "oit/LegacyOitPipelineSet";
    private static final String ENCODER = "com/mojang/renderpearl/api/commands/CommandEncoder";
    private static final String PASS = "com/mojang/renderpearl/api/commands/RenderPass";
    private static final String OLD_PIPELINE = "com/mojang/renderpearl/api/pipeline/RenderPipeline";
    private static final String PIPELINE = "com/mojang/blaze3d/pipeline/RenderPipeline";
    private static final String COMPILED = "Lcom/mojang/renderpearl/api/pipeline/CompiledRenderPipeline;";
    private static final String VIEW = "Lcom/mojang/renderpearl/api/textures/GpuTextureView;";
    private static final String SETUP_BUILDER = "net/minecraft/client/renderer/rendertype/RenderSetup$RenderSetupBuilder";
    private static final String OLD_OIT_SET = "net/minecraft/client/renderer/oit/OitPipelineSet";

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;
    private RetromodTransformer transformer;

    @BeforeEach
    void registerFor264() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        transformer = RetromodTransformer.getInstance();
        transformer.clearRedirectsForTesting();
        Mc26_3To26_4CoreMoves.register(transformer);
    }

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        transformer.clearRedirectsForTesting();
    }

    @Test
    void aPassAndItsPipelineGoThroughTheHelpersThatAddALayoutAndASubpass() {
        ClassNode mod = transformed(passMod(), "probe/PassMod");
        String args = "Ljava/util/function/Supplier;" + VIEW + "Ljava/util/Optional;" + VIEW + "Ljava/util/OptionalDouble;";
        assertTrue(calls(method(mod, "pass"), PASSES, "createRenderPass", "(L" + ENCODER + ";" + args + ")L" + PASS + ";"),
                "26.4 needs a layout, so the helper builds one from the textures");
        MethodNode draw = method(mod, "draw");
        assertTrue(calls(draw, PASSES, "getCompiledPipeline", "(L" + PIPELINE + ";)" + COMPILED),
                "the pipeline is compiled once the pass, and so its subpass, is known");
        assertTrue(calls(draw, PASSES, "setPipeline", "(L" + PASS + ";" + COMPILED + ")V"));
        assertFalse(calls(draw, PASS, "setPipeline", null), "the pass gets the pipeline through the helper");
        assertTrue(transformer.getSyntheticClasses().containsKey(PASSES), "the rebuilt helper ships with the mod");
        assertVerifies(mod);
    }

    @Test
    void oldConstantsReadTheRebuiltGettersOnBothOwners() {
        ClassNode mod = transformed(constantsMod(), "probe/ConstantsMod");
        MethodNode read = method(mod, "read");
        assertTrue(calls(read, PIPELINES, "entityTranslucent", "()L" + PIPELINE + ";"), "26.4 builds it from a variant");
        assertTrue(calls(read, PIPELINES, "crosshair", "()L" + PIPELINE + ";"), "26.4 keeps it on GuiPipeline");
        assertTrue(calls(read, SNIPPETS, "entity", "()L" + PIPELINE + "$Snippet;"), "a widened 26.3 snippet is rebuilt");
        assertTrue(calls(read, PIPELINES, "oitEntity", "()L" + OIT_SET + ";"), "an old transparency set is rebuilt too");
        assertFalse(reads(read, "net/minecraft/client/renderer/RenderPipelines"), "nothing reads the removed class");
        assertTrue(calls(read, PIPELINES, "register", "(L" + PIPELINE + ";)L" + PIPELINE + ";"),
                "26.4 compiles on first use, so registering hands the pipeline back");
        assertTrue(transformer.getSyntheticClasses().containsKey(SNIPPETS));
    }

    @Test
    void anOldTransparencySetBecomesTheRebuiltSetAndReachesTheRenderSetup() {
        ClassNode mod = transformed(oitMod(), "probe/OitMod");
        MethodNode set = method(mod, "set");
        assertTrue(calls(set, OIT_SET, "builder", null), "OitPipelineSet is gone in 26.4");
        assertTrue(calls(set, PIPELINES, "setOitPipelines", "(L" + SETUP_BUILDER + ";L" + OIT_SET + ";)L" + SETUP_BUILDER + ";"));
        assertTrue(transformer.getSyntheticClasses().containsKey(OIT_SET + "$Builder"), "the builder ships with the set");
        assertEquals(OIT_SET, transformer.getClassRedirects().get(OLD_OIT_SET));
    }

    @Test
    void aColorTargetWithAFormatIsMadeWithoutItAndAnOldDescriptorBuilderCollectsAttachments() {
        ClassNode mod = transformed(targetMod(), "probe/TargetMod");
        assertTrue(calls(method(mod, "target"), PIPELINES, "colorTargetState", null), "26.4's color target takes no format");
        MethodNode describe = method(mod, "describe");
        assertTrue(calls(describe, DESCRIPTORS, "builder", null));
        assertTrue(calls(describe, DESCRIPTORS, "withColorAttachment", null));
        assertTrue(calls(describe, DESCRIPTORS, "build", null), "the layout is made from the attachments at build");
        assertVerifies(mod);
    }

    @Test
    void aPipelineSubclassDropsThe26_3SortKeyFromItsSuperCall() {
        ClassNode mod = transformed(pipelineSubclass(), "probe/MyPipeline");
        MethodNode init = method(mod, "<init>");
        MethodInsnNode superCall = null;
        for (AbstractInsnNode insn : init.instructions) {
            if (insn instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKESPECIAL) superCall = call;
        }
        assertNotNull(superCall);
        assertEquals(PIPELINE, superCall.owner, "the class moved back to blaze3d in 26.4");
        assertTrue(superCall.desc.endsWith("Lcom/mojang/renderpearl/api/pipeline/PrimitiveTopology;I)V"),
                "26.4's constructor ends with the push constant size, not the sort key: " + superCall.desc);
        assertTrue(superCall.getPrevious() instanceof InsnNode pop && pop.getOpcode() == Opcodes.POP, "the sort key is popped");
    }

    @Test
    void theBufferSourceStandInNamesThe26_3TopologyClass() {
        assertEquals("com/mojang/renderpearl/api/pipeline/PrimitiveTopology",
                transformer.getClassRedirects().get("com/mojang/blaze3d/PrimitiveTopology"),
                "a 26.2 stand-in embedded in a 26.3 mod still names the old topology class");
    }

    // A 26.3 mod that opens a pass with a color and depth texture and draws with a compiled pipeline.
    private static byte[] passMod() {
        ClassWriter cw = classWriter("probe/PassMod", "java/lang/Object");
        String args = "Ljava/util/function/Supplier;" + VIEW + "Ljava/util/Optional;" + VIEW + "Ljava/util/OptionalDouble;";
        MethodVisitor pass = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "pass", "(L" + ENCODER + ";" + args + ")L" + PASS + ";",
                null, null);
        pass.visitCode();
        for (int i = 0; i <= 5; i++) pass.visitVarInsn(Opcodes.ALOAD, i);
        pass.visitMethodInsn(Opcodes.INVOKEINTERFACE, ENCODER, "createRenderPass", "(" + args + ")L" + PASS + ";", true);
        pass.visitInsn(Opcodes.ARETURN);
        pass.visitMaxs(0, 0);
        pass.visitEnd();
        MethodVisitor draw = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "draw", "(L" + PASS + ";L" + OLD_PIPELINE + ";)V",
                null, null);
        draw.visitCode();
        draw.visitVarInsn(Opcodes.ALOAD, 0);
        draw.visitVarInsn(Opcodes.ALOAD, 1);
        draw.visitMethodInsn(Opcodes.INVOKESTATIC, "com/mojang/blaze3d/systems/RenderSystem", "getCompiledPipeline",
                "(L" + OLD_PIPELINE + ";)" + COMPILED, false);
        draw.visitMethodInsn(Opcodes.INVOKEINTERFACE, PASS, "setPipeline", "(" + COMPILED + ")V", true);
        draw.visitInsn(Opcodes.RETURN);
        draw.visitMaxs(0, 0);
        draw.visitEnd();
        return finish(cw);
    }

    // A 26.3 mod that reads pipeline constants, a widened snippet and a transparency set, and registers a pipeline.
    private static byte[] constantsMod() {
        ClassWriter cw = classWriter("probe/ConstantsMod", "java/lang/Object");
        String owner = "net/minecraft/client/renderer/RenderPipelines";
        MethodVisitor read = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "read", "()V", null, null);
        read.visitCode();
        for (String[] field : new String[][] {{"ENTITY_TRANSLUCENT", "L" + OLD_PIPELINE + ";"}, {"CROSSHAIR", "L" + OLD_PIPELINE + ";"},
                {"ENTITY_SNIPPET", "L" + OLD_PIPELINE + "$Snippet;"}, {"OIT_ENTITY", "L" + OLD_OIT_SET + ";"}}) {
            read.visitFieldInsn(Opcodes.GETSTATIC, owner, field[0], field[1]);
            read.visitInsn(Opcodes.POP);
        }
        read.visitInsn(Opcodes.ACONST_NULL);
        read.visitMethodInsn(Opcodes.INVOKESTATIC, owner, "register", "(L" + OLD_PIPELINE + ";)L" + OLD_PIPELINE + ";", false);
        read.visitInsn(Opcodes.POP);
        read.visitInsn(Opcodes.RETURN);
        read.visitMaxs(0, 0);
        read.visitEnd();
        return finish(cw);
    }

    // A 26.3 mod that builds a transparency set and gives it to a render setup.
    private static byte[] oitMod() {
        ClassWriter cw = classWriter("probe/OitMod", "java/lang/Object");
        String builder = "L" + OLD_PIPELINE + "$Builder;";
        MethodVisitor set = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "set", "(L" + SETUP_BUILDER + ";" + builder + ")V",
                null, null);
        set.visitCode();
        set.visitVarInsn(Opcodes.ALOAD, 0);
        set.visitLdcInsn("mymod");
        set.visitVarInsn(Opcodes.ALOAD, 1);
        set.visitMethodInsn(Opcodes.INVOKESTATIC, OLD_OIT_SET, "builder", "(Ljava/lang/String;" + builder + ")L" + OLD_OIT_SET + "$Builder;",
                false);
        set.visitMethodInsn(Opcodes.INVOKEVIRTUAL, OLD_OIT_SET + "$Builder", "build", "()L" + OLD_OIT_SET + ";", false);
        set.visitMethodInsn(Opcodes.INVOKEVIRTUAL, SETUP_BUILDER, "setOitPipelines", "(L" + OLD_OIT_SET + ";)L" + SETUP_BUILDER + ";",
                false);
        set.visitInsn(Opcodes.POP);
        set.visitInsn(Opcodes.RETURN);
        set.visitMaxs(0, 0);
        set.visitEnd();
        return finish(cw);
    }

    // A 26.3 mod that makes a color target with a format and describes a pass with the old builder.
    private static byte[] targetMod() {
        ClassWriter cw = classWriter("probe/TargetMod", "java/lang/Object");
        String state = "com/mojang/renderpearl/api/pipeline/ColorTargetState";
        String format = "Lcom/mojang/renderpearl/api/GpuFormat;";
        MethodVisitor target = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "target", "(" + format + ")L" + state + ";", null,
                null);
        target.visitCode();
        target.visitTypeInsn(Opcodes.NEW, state);
        target.visitInsn(Opcodes.DUP);
        target.visitMethodInsn(Opcodes.INVOKESTATIC, "java/util/Optional", "empty", "()Ljava/util/Optional;", false);
        target.visitVarInsn(Opcodes.ALOAD, 0);
        target.visitIntInsn(Opcodes.BIPUSH, 15);
        target.visitMethodInsn(Opcodes.INVOKESPECIAL, state, "<init>", "(Ljava/util/Optional;" + format + "I)V", false);
        target.visitInsn(Opcodes.ARETURN);
        target.visitMaxs(0, 0);
        target.visitEnd();
        String descriptor = "com/mojang/renderpearl/api/commands/RenderPassDescriptor";
        String builder = "L" + descriptor + "$Builder;";
        MethodVisitor describe = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "describe",
                "(Ljava/util/function/Supplier;" + VIEW + ")L" + descriptor + ";", null, null);
        describe.visitCode();
        describe.visitVarInsn(Opcodes.ALOAD, 0);
        describe.visitMethodInsn(Opcodes.INVOKESTATIC, descriptor, "builder", "(Ljava/util/function/Supplier;)" + builder, false);
        describe.visitVarInsn(Opcodes.ALOAD, 1);
        describe.visitMethodInsn(Opcodes.INVOKEVIRTUAL, descriptor + "$Builder", "withColorAttachment", "(" + VIEW + ")" + builder, false);
        describe.visitMethodInsn(Opcodes.INVOKEVIRTUAL, descriptor + "$Builder", "build", "()L" + descriptor + ";", false);
        describe.visitInsn(Opcodes.ARETURN);
        describe.visitMaxs(0, 0);
        describe.visitEnd();
        return finish(cw);
    }

    // A 26.3 pipeline subclass, as Xaero's minimap wraps pipelines, calling the constructor that took a sort key.
    private static byte[] pipelineSubclass() {
        ClassWriter cw = classWriter("probe/MyPipeline", OLD_PIPELINE);
        String pearl = "Lcom/mojang/renderpearl/api/pipeline/";
        String desc = "(Lnet/minecraft/resources/Identifier;Ljava/util/Map;Lnet/minecraft/client/renderer/ShaderDefines;"
                + "Ljava/util/Collection;[" + pearl + "ColorTargetState;" + pearl + "DepthStencilState;" + pearl + "PolygonMode;Z["
                + "Lcom/mojang/renderpearl/api/vertex/VertexFormat;" + pearl + "PrimitiveTopology;II)V";
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        for (int i = 0; i < 7; i++) init.visitInsn(Opcodes.ACONST_NULL);
        init.visitInsn(Opcodes.ICONST_1);
        init.visitInsn(Opcodes.ACONST_NULL);
        init.visitInsn(Opcodes.ACONST_NULL);
        init.visitInsn(Opcodes.ICONST_0);
        init.visitInsn(Opcodes.ICONST_5);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, OLD_PIPELINE, "<init>", desc, false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        return finish(cw);
    }

    private ClassNode transformed(byte[] bytes, String name) {
        return read(transformer.transformClass(bytes, name));
    }

    private static ClassWriter classWriter(String name, String superName) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, name, null, superName, null);
        return cw;
    }

    private static byte[] finish(ClassWriter cw) {
        cw.visitEnd();
        return cw.toByteArray();
    }

    // The basic verifier checks stack and local shapes without loading Minecraft classes, which are not on the test path.
    private static void assertVerifies(ClassNode node) {
        for (MethodNode method : node.methods) {
            try {
                new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
            } catch (AnalyzerException e) {
                throw new AssertionError(node.name + "." + method.name + method.desc + ": " + e.getMessage(), e);
            }
        }
    }

    private static ClassNode read(byte[] bytes) {
        assertNotNull(bytes, "the class must be transformed");
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow();
    }

    private static boolean calls(MethodNode method, String owner, String name, String desc) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(owner) && call.name.equals(name)
                    && (desc == null || call.desc.equals(desc))) {
                return true;
            }
        }
        return false;
    }

    private static boolean reads(MethodNode method, String owner) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof FieldInsnNode field && field.owner.equals(owner)) return true;
        }
        return false;
    }
}
