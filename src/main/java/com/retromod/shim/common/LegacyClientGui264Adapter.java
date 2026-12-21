/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.Set;

/** Gives old classes the 26.4 members the game calls instead of their old ones: glyph pipelines, option buttons, extractor poses. */
public final class LegacyClientGui264Adapter {

    private static final Logger LOGGER = LoggerFactory.getLogger("retromod-client-gui-264");

    private static final String FONT = "net/minecraft/client/gui/font/";
    private static final Set<String> TEXT_RENDERABLES = Set.of(FONT + "TextRenderable", FONT + "TextRenderable$Styled",
            FONT + "PlainTextRenderable");
    private static final String OLD_PIPELINE = "()Lcom/mojang/blaze3d/pipeline/RenderPipeline;";
    private static final String NEW_PIPELINE = "()Lnet/minecraft/client/gui/GuiPipeline;";
    private static final String OPTION = "net/minecraft/client/OptionInstance";
    private static final Set<String> VALUE_SETS = Set.of(OPTION + "$ValueSet", OPTION + "$CycleableValueSet",
            OPTION + "$SliderableValueSet");
    private static final String FACTORY = "()L" + OPTION + "$ButtonFactory;";
    private static final String EXTRACTOR = "net/minecraft/client/gui/GuiGraphicsExtractor";
    private static final String STACK = "Lorg/joml/Matrix3x2fStack;";
    private static final String OLD_EXTRACTOR = "(Lnet/minecraft/client/Minecraft;" + STACK
            + "Lnet/minecraft/client/renderer/state/gui/GuiRenderState;II)V";
    private static final String NEW_EXTRACTOR = "(Lnet/minecraft/client/Minecraft;Lnet/minecraft/client/renderer/state/gui/GuiRenderState;II)V";

    private LegacyClientGui264Adapter() {}

    /** Returns the original bytes when the class has nothing to adapt or adapting fails. */
    public static byte[] apply(byte[] classBytes) {
        if (classBytes == null) return null;
        String text = new String(classBytes, StandardCharsets.ISO_8859_1);
        boolean glyph = text.contains("guiPipeline");
        boolean values = text.contains("OptionInstance$");
        boolean extractor = text.contains(STACK) && text.contains(EXTRACTOR);
        if (!glyph && !values && !extractor) return classBytes;
        try {
            ClassReader reader = new ClassReader(classBytes);
            ClassNode node = new ClassNode();
            reader.accept(node, 0);
            if ((node.access & Opcodes.ACC_INTERFACE) != 0 || StaticFieldIdStamper.isMixin(node)) return classBytes;
            int changes = 0;
            if (glyph) changes += addPipelineBridge(node);
            if (values) changes += addButtonFactoryBridge(node);
            if (extractor) changes += keepExtractorPose(node);
            if (changes == 0) return classBytes;
            // The added methods and the rewritten super call have no branches, so the class's frames stay valid.
            ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
            node.accept(writer);
            LOGGER.debug("Adapted {} old client GUI member(s) in {}", changes, node.name);
            return writer.toByteArray();
        } catch (Throwable t) {
            LOGGER.debug("Old client GUI adaptation skipped ({}); left unchanged", t.toString());
            return classBytes;
        }
    }

    // A glyph that declares 26.3's guiPipeline gets 26.4's, which wraps the pipeline the old one returns.
    private static int addPipelineBridge(ClassNode node) {
        boolean old = declared(node, "guiPipeline", OLD_PIPELINE) != null;
        if (!old || !implementsAny(node, TEXT_RENDERABLES) || declared(node, "guiPipeline", NEW_PIPELINE) != null) return 0;
        MethodNode bridge = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_SYNTHETIC, "guiPipeline", NEW_PIPELINE, null, null);
        bridge.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        bridge.instructions.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, node.name, "guiPipeline", OLD_PIPELINE, false));
        bridge.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, Mc26_3To26_4CoreMoves.GUI_PIPELINES, "of",
                "(Lcom/mojang/blaze3d/pipeline/RenderPipeline;)Lnet/minecraft/client/gui/GuiPipeline;", false));
        bridge.instructions.add(new InsnNode(Opcodes.ARETURN));
        node.methods.add(bridge);
        return 1;
    }

    // A value set that builds its own button, or relied on 26.3's default, answers 26.4's buttonFactory through the helper.
    private static int addButtonFactoryBridge(ClassNode node) {
        if (!implementsAny(node, VALUE_SETS) || declared(node, "buttonFactory", FACTORY) != null) return 0;
        MethodNode bridge = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_SYNTHETIC, "buttonFactory", FACTORY, null, null);
        bridge.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        bridge.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, LegacyClientGui264.VALUE_SETS, "buttonFactory",
                "(Ljava/lang/Object;)L" + OPTION + "$ButtonFactory;", false));
        bridge.instructions.add(new InsnNode(Opcodes.ARETURN));
        node.methods.add(bridge);
        return 1;
    }

    // super(minecraft, pose, state, x, y) becomes: hand the pose over, the 26.4 super call, then make it the extractor's pose.
    private static int keepExtractorPose(ClassNode node) {
        if (!EXTRACTOR.equals(node.superName)) return 0;
        int changes = 0;
        for (MethodNode method : node.methods) {
            if (!method.name.equals("<init>") || method.instructions == null) continue;
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (!(insn instanceof MethodInsnNode call) || call.getOpcode() != Opcodes.INVOKESPECIAL
                        || !call.owner.equals(EXTRACTOR) || !call.name.equals("<init>") || !call.desc.equals(OLD_EXTRACTOR)) {
                    continue;
                }
                // [.., minecraft, pose, state, x, y]: the three above the pose wait in new locals while the pose is stashed.
                int base = method.maxLocals;
                method.maxLocals += 3;
                InsnList before = new InsnList();
                before.add(new VarInsnNode(Opcodes.ISTORE, base + 1));
                before.add(new VarInsnNode(Opcodes.ISTORE, base));
                before.add(new VarInsnNode(Opcodes.ASTORE, base + 2));
                before.add(new MethodInsnNode(Opcodes.INVOKESTATIC, LegacyClientGui264.EXTRACTORS, "stashPose", "(" + STACK + ")V",
                        false));
                before.add(new VarInsnNode(Opcodes.ALOAD, base + 2));
                before.add(new VarInsnNode(Opcodes.ILOAD, base));
                before.add(new VarInsnNode(Opcodes.ILOAD, base + 1));
                method.instructions.insertBefore(call, before);
                call.desc = NEW_EXTRACTOR;
                InsnList after = new InsnList();
                after.add(new VarInsnNode(Opcodes.ALOAD, 0));
                after.add(new MethodInsnNode(Opcodes.INVOKESTATIC, LegacyClientGui264.EXTRACTORS, "claimPose",
                        "(L" + EXTRACTOR + ";)V", false));
                method.instructions.insert(call, after);
                changes++;
            }
        }
        return changes;
    }

    private static boolean implementsAny(ClassNode node, Set<String> interfaces) {
        for (String iface : node.interfaces) {
            if (interfaces.contains(iface)) return true;
        }
        return false;
    }

    private static MethodNode declared(ClassNode node, String name, String desc) {
        for (MethodNode method : node.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) return method;
        }
        return null;
    }
}
