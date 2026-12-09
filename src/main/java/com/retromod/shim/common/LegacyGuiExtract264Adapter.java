/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.util.SafeClassWriter;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Keeps old screen and widget render overrides and calls working on 26.4, whose render methods dropped the mouse and tick arguments. */
public final class LegacyGuiExtract264Adapter {

    private static final Logger LOGGER = LoggerFactory.getLogger("retromod-gui-extract");

    public static final String FLAG = "gui-extract-264";
    static final String GUI = "net/minecraft/client/gui/GuiGraphicsExtractor";
    private static final String G = "L" + GUI + ";";
    static final String NEW_DESC = "(" + G + ")V";

    /** Which of the dropped arguments a method took, read back from the extractor in its bridge. */
    enum Shape {
        MOUSE_AND_TICK("(" + G + "IIF)V", true, true),
        MOUSE("(" + G + "II)V", true, false),
        TICK("(" + G + "F)V", false, true);

        final String oldDesc;
        final boolean mouse;
        final boolean tick;

        Shape(String oldDesc, boolean mouse, boolean tick) {
            this.oldDesc = oldDesc;
            this.mouse = mouse;
            this.tick = tick;
        }
    }

    // No 26.4 class keeps any of these names with its old arguments, so an old call on a vanilla owner is always stale.
    static final Map<String, Shape> OLD = Map.of(
            "extractRenderState", Shape.MOUSE_AND_TICK,
            "extractWidgetRenderState", Shape.MOUSE_AND_TICK,
            "extractBackground", Shape.MOUSE_AND_TICK,
            "extractRenderStateWithTooltipAndSubtitles", Shape.MOUSE_AND_TICK,
            "extractTooltipForNextRenderPass", Shape.MOUSE,
            "extractPanorama", Shape.TICK);

    private LegacyGuiExtract264Adapter() {}

    /** Turns the adapter on for every class the transformer handles; the 26.4 shim calls it. */
    public static void register(RetromodTransformer transformer) {
        transformer.enablePostProcess(FLAG);
    }

    /** Returns the original bytes when the class has no old render method or call, or when rewriting fails. */
    public static byte[] apply(byte[] classBytes) {
        if (classBytes == null || !new String(classBytes, StandardCharsets.ISO_8859_1).contains(G)) {
            return classBytes;
        }
        try {
            ClassReader reader = new ClassReader(classBytes);
            ClassNode node = new ClassNode();
            reader.accept(node, 0);
            Function<String, byte[]> jarClasses = RetromodTransformer::readCurrentJarClassForAdapter;
            int changes = rewriteCalls(node, jarClasses);
            changes += addBridges(node);
            if (changes == 0) return classBytes;
            SafeClassWriter writer = new SafeClassWriter(reader, ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            node.accept(writer);
            LOGGER.debug("Adapted {} old GUI render call(s) or override(s) in {}", changes, node.name);
            return writer.toByteArray();
        } catch (Throwable t) {
            LOGGER.debug("Old GUI render adaptation skipped ({}); left unchanged", t.toString());
            return classBytes;
        }
    }

    // A call to an old render method that ends at a vanilla class drops the arguments 26.4 no longer takes.
    private static int rewriteCalls(ClassNode node, Function<String, byte[]> jarClasses) {
        int changes = 0;
        for (MethodNode method : node.methods) {
            if (method.instructions == null) continue;
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (!(insn instanceof MethodInsnNode call) || call.getOpcode() == Opcodes.INVOKESTATIC) continue;
                Shape shape = OLD.get(call.name);
                if (shape == null || !shape.oldDesc.equals(call.desc)) continue;
                if (modDeclares(call.owner, call.name, call.desc, node, jarClasses)) continue;
                InsnList pops = new InsnList();
                if (shape.tick) pops.add(new InsnNode(Opcodes.POP));
                if (shape.mouse) {
                    pops.add(new InsnNode(Opcodes.POP));
                    pops.add(new InsnNode(Opcodes.POP));
                }
                method.instructions.insertBefore(call, pops);
                call.desc = NEW_DESC;
                changes++;
            }
        }
        return changes;
    }

    // An override of an old render method gets the new one, which calls it with the extractor's own mouse and tick.
    private static int addBridges(ClassNode node) {
        if ((node.access & Opcodes.ACC_INTERFACE) != 0 || StaticFieldIdStamper.isMixin(node)) return 0;
        List<MethodNode> bridges = new ArrayList<>();
        for (MethodNode method : node.methods) {
            Shape shape = OLD.get(method.name);
            if (shape == null || !shape.oldDesc.equals(method.desc)) continue;
            if ((method.access & Opcodes.ACC_STATIC) != 0 || (method.access & Opcodes.ACC_PRIVATE) != 0) continue;
            if (declares(node, method.name, NEW_DESC)) continue;
            bridges.add(bridge(node.name, method, shape));
        }
        node.methods.addAll(bridges);
        return bridges.size();
    }

    private static MethodNode bridge(String owner, MethodNode old, Shape shape) {
        int access = old.access & (Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED);
        MethodNode bridge = new MethodNode(access, old.name, NEW_DESC, null, null);
        InsnList code = bridge.instructions;
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new VarInsnNode(Opcodes.ALOAD, 1));
        if (shape.mouse) {
            code.add(new VarInsnNode(Opcodes.ALOAD, 1));
            code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, GUI, "mouseX", "()I", false));
            code.add(new VarInsnNode(Opcodes.ALOAD, 1));
            code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, GUI, "mouseY", "()I", false));
        }
        if (shape.tick) {
            code.add(new VarInsnNode(Opcodes.ALOAD, 1));
            code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, GUI, "partialTicks", "()F", false));
        }
        code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, owner, old.name, old.desc, false));
        code.add(new InsnNode(Opcodes.RETURN));
        bridge.maxLocals = 2;
        bridge.maxStack = 5;
        return bridge;
    }

    // Whether the call's owner, or a class above it in this jar, still declares the old method itself.
    private static boolean modDeclares(String owner, String name, String desc, ClassNode self,
            Function<String, byte[]> jarClasses) {
        String current = owner;
        for (int depth = 0; current != null && depth < 32; depth++) {
            if (current.startsWith("net/minecraft/") || current.startsWith("com/mojang/")) return false;
            ClassNode node = current.equals(self.name) ? self : read(current, jarClasses);
            if (node == null) return true;
            if (declares(node, name, desc)) return true;
            current = node.superName;
        }
        return true;
    }

    private static ClassNode read(String name, Function<String, byte[]> jarClasses) {
        byte[] bytes = jarClasses.apply(name);
        if (bytes == null) return null;
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return node;
    }

    private static boolean declares(ClassNode node, String name, String desc) {
        for (MethodNode method : node.methods) {
            if (name.equals(method.name) && desc.equals(method.desc)) return true;
        }
        return false;
    }
}
