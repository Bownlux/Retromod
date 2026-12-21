/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.RetromodTransformer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/** 26.4's GUI draws take a GuiPipeline; an old point on the RenderPipeline draw follows the call, and its handler gets the new argument. */
class MixinGuiPipelineCallsTest {

    private static final String EXTRACTOR = "net/minecraft/client/gui/GuiGraphicsExtractor";
    private static final String GUI_PIPELINE = "net/minecraft/client/gui/GuiPipeline";
    private static final String PIPELINE = "com/mojang/blaze3d/pipeline/RenderPipeline";
    private static final String HUD = "net/minecraft/client/gui/Hud";
    private static final String ID = "Lnet/minecraft/resources/Identifier;";
    private static final String OPERATION = "Lcom/llamalad7/mixinextras/injector/wrapoperation/Operation;";
    private static final String OLD_CALL = "L" + EXTRACTOR + ";blitSprite(L" + PIPELINE + ";" + ID + "IIII)V";
    private static final String NEW_CALL = "L" + EXTRACTOR + ";blitSprite(L" + GUI_PIPELINE + ";" + ID + "IIII)V";
    private static final String HUD_MIXIN = "com/example/mixin/CrosshairMixin";

    @TempDir
    Path dir;

    @Test
    @DisplayName("Crosshair mixins on 26.4: every point follows the draw, a condition reads the pipeline the GuiPipeline draws with")
    void pointsFollowTheDrawAndHandlersTakeTheGuiPipeline() throws Exception {
        MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(transformer(true));

        ClassNode out = read(mixins.applyPostRemapRepairs(crosshairMixin()));

        for (String name : List.of("mod$before", "mod$offset", "mod$condition", "mod$wrap")) {
            assertEquals(NEW_CALL, atTarget(method(out, name)), name + " points at the draw 26.4's HUD calls");
        }
        assertEquals("(I)I", method(out, "mod$offset").desc, "a handler of the x position needs no new type");
        MethodNode condition = method(out, "mod$condition");
        assertEquals("(L" + EXTRACTOR + ";L" + GUI_PIPELINE + ";" + ID + "IIII)Z", condition.desc);
        assertTrue(callsPipelineThenReads(condition), "the handler reads the RenderPipeline it was written for");
        MethodNode wrap = method(out, "mod$wrap");
        assertEquals("(L" + EXTRACTOR + ";L" + GUI_PIPELINE + ";" + ID + "IIII" + OPERATION + ")V", wrap.desc);
        assertTrue(storesParameterInArray(wrap, 2), "the original call gets the GuiPipeline it now takes");
        verify(out);
    }

    @Test
    @DisplayName("On 26.3, where the draw still takes a RenderPipeline, nothing changes")
    void olderHostIsLeftAlone() throws Exception {
        byte[] original = crosshairMixin();
        assertSame(original, MixinGuiPipelineCalls.apply(original, transformer(false).getFuzzyResolver()));
    }

    @Test
    @DisplayName("A ModifyArg of the pipeline itself is left alone, since it would hand the draw the old type")
    void pipelineModifierIsDeclined() throws Exception {
        ClassWriter cw = mixinWriter();
        MethodVisitor mv = handler(cw, "mod$pipeline", "(L" + PIPELINE + ";)L" + PIPELINE + ";",
                "Lorg/spongepowered/asm/mixin/injection/ModifyArg;", 0);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitInsn(Opcodes.ARETURN);
        finishMethod(mv);
        byte[] bytes = finish(cw);

        assertSame(bytes, MixinGuiPipelineCalls.apply(bytes, transformer(true).getFuzzyResolver()));
    }

    @Test
    @DisplayName("A WrapOperation that hands its Operation to a helper, or the call its own pipeline, is left alone")
    void wrapsThatPassAnotherPipelineAreDeclined() throws Exception {
        String call = "L" + EXTRACTOR + ";L" + PIPELINE + ";" + ID + "IIII";
        ClassWriter cw = mixinWriter();
        // Dynamic Crosshair and Smooth Scroll capture the Operation in a lambda that calls it with the converted pipeline.
        MethodVisitor helper = handler(cw, "mod$helper", "(" + call + OPERATION + ")V",
                "Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;", -1);
        helper.visitVarInsn(Opcodes.ALOAD, 8);
        helper.visitVarInsn(Opcodes.ALOAD, 2);
        helper.visitMethodInsn(Opcodes.INVOKESTATIC, "com/example/Draws", "later", "(" + OPERATION + "L" + PIPELINE + ";)V", false);
        helper.visitInsn(Opcodes.RETURN);
        finishMethod(helper);
        // A handler that swaps in a pipeline of its own would hand the call a RenderPipeline it now casts to GuiPipeline.
        MethodVisitor swap = handler(cw, "mod$swap", "(" + call + OPERATION + ")V",
                "Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;", -1);
        swap.visitVarInsn(Opcodes.ALOAD, 8);
        swap.visitInsn(Opcodes.ICONST_2);
        swap.visitTypeInsn(Opcodes.ANEWARRAY, "java/lang/Object");
        swap.visitInsn(Opcodes.DUP);
        swap.visitInsn(Opcodes.ICONST_0);
        swap.visitVarInsn(Opcodes.ALOAD, 1);
        swap.visitInsn(Opcodes.AASTORE);
        swap.visitInsn(Opcodes.DUP);
        swap.visitInsn(Opcodes.ICONST_1);
        swap.visitFieldInsn(Opcodes.GETSTATIC, "com/example/Draws", "OWN_PIPELINE", "L" + PIPELINE + ";");
        swap.visitInsn(Opcodes.AASTORE);
        swap.visitMethodInsn(Opcodes.INVOKEINTERFACE, OPERATION.substring(1, OPERATION.length() - 1), "call",
                "([Ljava/lang/Object;)Ljava/lang/Object;", true);
        swap.visitInsn(Opcodes.POP);
        swap.visitInsn(Opcodes.RETURN);
        finishMethod(swap);
        byte[] bytes = finish(cw);

        assertSame(bytes, MixinGuiPipelineCalls.apply(bytes, transformer(true).getFuzzyResolver()),
                "both handlers stay on the old draw, where they find nothing, instead of failing at the cast");
    }

    private RetromodTransformer transformer(boolean host264) throws Exception {
        java.lang.reflect.Constructor<RetromodTransformer> constructor = RetromodTransformer.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        RetromodTransformer transformer = constructor.newInstance();
        transformer.initFuzzyResolver(hostJar(host264));
        return transformer;
    }

    private Path hostJar(boolean host264) throws Exception {
        Path jar = dir.resolve(host264 ? "client-26.4.jar" : "client-26.3.jar");
        ClassWriter extractor = new ClassWriter(0);
        extractor.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, EXTRACTOR, null, "java/lang/Object", null);
        String pipeline = host264 ? GUI_PIPELINE : PIPELINE;
        extractor.visitMethod(Opcodes.ACC_PUBLIC, "blitSprite", "(L" + pipeline + ";" + ID + "IIII)V", null, null).visitEnd();
        ClassWriter hud = new ClassWriter(0);
        hud.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, HUD, null, "java/lang/Object", null);
        hud.visitMethod(Opcodes.ACC_PRIVATE, "extractCrosshair", "(L" + EXTRACTOR + ";)V", null, null).visitEnd();
        List<ClassWriter> classes = new ArrayList<>(List.of(extractor, hud));
        if (host264) {
            ClassWriter gui = new ClassWriter(0);
            gui.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, GUI_PIPELINE, null, "java/lang/Object", null);
            gui.visitMethod(Opcodes.ACC_PUBLIC, "pipeline", "()L" + PIPELINE + ";", null, null).visitEnd();
            classes.add(gui);
        }
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            for (ClassWriter cw : classes) {
                byte[] bytes = finish(cw);
                out.putNextEntry(new JarEntry(new ClassReader(bytes).getClassName() + ".class"));
                out.write(bytes);
                out.closeEntry();
            }
        }
        return jar;
    }

    /** A 26.3 crosshair mixin as translated for 26.4: an Inject, a ModifyArg, a WrapWithCondition and a WrapOperation on the draw. */
    private static byte[] crosshairMixin() {
        ClassWriter cw = mixinWriter();
        MethodVisitor before = handler(cw, "mod$before", "(Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V",
                "Lorg/spongepowered/asm/mixin/injection/Inject;", -1);
        before.visitInsn(Opcodes.RETURN);
        finishMethod(before);
        MethodVisitor offset = handler(cw, "mod$offset", "(I)I", "Lorg/spongepowered/asm/mixin/injection/ModifyArg;", 2);
        offset.visitVarInsn(Opcodes.ILOAD, 1);
        offset.visitInsn(Opcodes.IRETURN);
        finishMethod(offset);
        String call = "L" + EXTRACTOR + ";L" + PIPELINE + ";" + ID + "IIII";
        MethodVisitor condition = handler(cw, "mod$condition", "(" + call + ")Z",
                "Lcom/llamalad7/mixinextras/injector/v2/WrapWithCondition;", -1);
        condition.visitVarInsn(Opcodes.ALOAD, 2);
        condition.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Object", "hashCode", "()I", false);
        condition.visitInsn(Opcodes.POP);
        condition.visitInsn(Opcodes.ICONST_1);
        condition.visitInsn(Opcodes.IRETURN);
        finishMethod(condition);
        MethodVisitor wrap = handler(cw, "mod$wrap", "(" + call + OPERATION + ")V",
                "Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;", -1);
        wrap.visitVarInsn(Opcodes.ALOAD, 8);
        wrap.visitInsn(Opcodes.ICONST_2);
        wrap.visitTypeInsn(Opcodes.ANEWARRAY, "java/lang/Object");
        wrap.visitInsn(Opcodes.DUP);
        wrap.visitInsn(Opcodes.ICONST_0);
        wrap.visitVarInsn(Opcodes.ALOAD, 1);
        wrap.visitInsn(Opcodes.AASTORE);
        wrap.visitInsn(Opcodes.DUP);
        wrap.visitInsn(Opcodes.ICONST_1);
        wrap.visitVarInsn(Opcodes.ALOAD, 2);
        wrap.visitInsn(Opcodes.AASTORE);
        wrap.visitMethodInsn(Opcodes.INVOKEINTERFACE, OPERATION.substring(1, OPERATION.length() - 1), "call",
                "([Ljava/lang/Object;)Ljava/lang/Object;", true);
        wrap.visitInsn(Opcodes.POP);
        wrap.visitInsn(Opcodes.RETURN);
        finishMethod(wrap);
        return finish(cw);
    }

    private static ClassWriter mixinWriter() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, HUD_MIXIN, null, "java/lang/Object", null);
        AnnotationVisitor mixin = cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        AnnotationVisitor value = mixin.visitArray("value");
        value.visit(null, Type.getObjectType(HUD));
        value.visitEnd();
        mixin.visitEnd();
        return cw;
    }

    /** A handler on extractCrosshair at the old draw, its point written as a list as Loom ships it. */
    private static MethodVisitor handler(ClassWriter cw, String name, String desc, String injector, int index) {
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, name, desc, null, null);
        AnnotationVisitor annotation = mv.visitAnnotation(injector, false);
        AnnotationVisitor method = annotation.visitArray("method");
        method.visit(null, "extractCrosshair");
        method.visitEnd();
        AnnotationVisitor ats = annotation.visitArray("at");
        AnnotationVisitor at = ats.visitAnnotation(null, "Lorg/spongepowered/asm/mixin/injection/At;");
        at.visit("value", "INVOKE");
        at.visit("target", OLD_CALL);
        at.visitEnd();
        ats.visitEnd();
        if (index >= 0) annotation.visit("index", index);
        annotation.visitEnd();
        mv.visitCode();
        return mv;
    }

    private static void finishMethod(MethodVisitor mv) {
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static byte[] finish(ClassWriter cw) {
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static ClassNode read(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow(() -> new AssertionError("no " + name));
    }

    private static String atTarget(MethodNode handler) {
        for (AnnotationNode annotation : handler.invisibleAnnotations) {
            for (int i = 0; i < annotation.values.size(); i += 2) {
                if (!"at".equals(annotation.values.get(i))) continue;
                AnnotationNode at = (AnnotationNode) ((List<?>) annotation.values.get(i + 1)).get(0);
                for (int j = 0; j < at.values.size(); j += 2) {
                    if ("target".equals(at.values.get(j))) return (String) at.values.get(j + 1);
                }
            }
        }
        return null;
    }

    /** The handler converts the GuiPipeline parameter with pipeline() first and reads only the converted local after. */
    private static boolean callsPipelineThenReads(MethodNode handler) {
        AbstractInsnNode first = handler.instructions.getFirst();
        while (first.getOpcode() < 0) first = first.getNext();
        if (!(first instanceof VarInsnNode load) || load.var != 2) return false;
        if (!(first.getNext() instanceof MethodInsnNode call) || !call.name.equals("pipeline")) return false;
        int converted = ((VarInsnNode) call.getNext()).var;
        for (AbstractInsnNode insn = call.getNext().getNext(); insn != null; insn = insn.getNext()) {
            if (insn instanceof VarInsnNode var && var.var == 2) return false;
            if (insn instanceof VarInsnNode var && var.var == converted && var.getOpcode() == Opcodes.ALOAD) return true;
        }
        return false;
    }

    private static boolean storesParameterInArray(MethodNode handler, int slot) {
        for (AbstractInsnNode insn : handler.instructions) {
            if (insn instanceof VarInsnNode var && var.var == slot && var.getNext().getOpcode() == Opcodes.AASTORE) return true;
        }
        return false;
    }

    private static void verify(ClassNode node) throws Exception {
        for (MethodNode method : node.methods) {
            if ((method.access & Opcodes.ACC_ABSTRACT) == 0) new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
        }
    }
}
