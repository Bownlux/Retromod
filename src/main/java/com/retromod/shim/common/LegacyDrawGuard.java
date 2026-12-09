/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TryCatchBlockNode;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Guards old drawing methods that the rebuilt model-view and tesselator calls now run: a missing game member skips the method and is logged once. */
public final class LegacyDrawGuard {

    public static final String FLAG = "legacy-draw-guard";
    static final String SKIPS = RebuiltApiClasses.ROOT + "minecraft/client/renderer/LegacyDrawSkips";
    /** The rebuilt classes whose calls mark a method as old drawing code. */
    static final Set<String> HELPERS = Set.of(LegacyRenderAccessBridge.MODEL_VIEW, LegacyRenderAccessBridge.MODEL_VIEW_UPLOAD,
            LegacyImmediateBuilderBridge.BUILDERS, LegacyImmediateBuilderBridge.DRAWS);
    private static final String LINKAGE = "java/lang/LinkageError";

    private LegacyDrawGuard() {}

    public static void register(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, SKIPS);
        t.enablePostProcess(FLAG);
    }

    /** Wraps each void method of a mod class that calls one of the helpers. */
    public static byte[] apply(byte[] bytes) {
        if (bytes == null) return null;
        // Most classes name none of the helpers, so a look at the constant pool skips the full read.
        String text = new String(bytes, StandardCharsets.ISO_8859_1);
        if (HELPERS.stream().noneMatch(text::contains)) return bytes;
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        // Classes before Java 7 may leave out stack map frames, which the wrap would have to add everywhere.
        if (node.name.startsWith("com/retromod/") || (node.access & Opcodes.ACC_INTERFACE) != 0
                || (node.version & 0xFFFF) < Opcodes.V1_7) {
            return bytes;
        }
        boolean changed = false;
        // A method the pose stack GUI bridge calls already falls back to the host's own when it fails.
        java.util.Set<String> bridged = com.retromod.shim.forge.LegacyPoseGraphicsAdapter.bridgedOldMethods(node);
        for (MethodNode method : node.methods) {
            if (!guards(method) || bridged.contains(method.name + method.desc)) continue;
            wrap(node, method);
            changed = true;
        }
        if (!changed) return bytes;
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    /** A void method with code that calls a helper and is not wrapped yet. */
    static boolean guards(MethodNode method) {
        if (method.name.startsWith("<") || (method.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0
                || Type.getReturnType(method.desc).getSort() != Type.VOID) {
            return false;
        }
        boolean draws = false;
        for (AbstractInsnNode insn : method.instructions) {
            if (!(insn instanceof MethodInsnNode call)) continue;
            if (call.owner.equals(SKIPS)) return false;
            draws |= HELPERS.contains(call.owner);
        }
        return draws;
    }

    /**
     * {@code if (skips(name)) return; try { body } catch (LinkageError e) { skipped(e, name); }}: the first failure skips the
     * rest of that call, and later calls return at once, so a frame-by-frame draw fails and logs once.
     */
    static void wrap(ClassNode owner, MethodNode method) {
        String name = owner.name.replace('/', '.') + "." + method.name;
        InsnList code = method.instructions;
        boolean leadingFrame = startsWithFrame(code);
        LabelNode body = new LabelNode();
        LabelNode start = new LabelNode();
        LabelNode end = new LabelNode();
        LabelNode handler = new LabelNode();

        InsnList head = new InsnList();
        head.add(new LdcInsnNode(name));
        head.add(new MethodInsnNode(Opcodes.INVOKESTATIC, SKIPS, "skips", "(Ljava/lang/String;)Z", false));
        head.add(new JumpInsnNode(Opcodes.IFEQ, body));
        head.add(new InsnNode(Opcodes.RETURN));
        head.add(body);
        // Code that starts at a branch target already carries the frame for this spot.
        if (!leadingFrame) head.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
        head.add(start);
        code.insert(head);

        code.add(end);
        code.add(handler);
        Object[] locals = argumentFrame(owner.name, method);
        code.add(new FrameNode(Opcodes.F_FULL, locals.length, locals, 1, new Object[]{LINKAGE}));
        code.add(new LdcInsnNode(name));
        code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, SKIPS, "skipped", "(L" + LINKAGE + ";Ljava/lang/String;)V", false));
        code.add(new InsnNode(Opcodes.RETURN));
        // Last, so the method's own handlers still catch first.
        method.tryCatchBlocks.add(new TryCatchBlockNode(start, end, handler, LINKAGE));
    }

    private static boolean startsWithFrame(InsnList code) {
        for (AbstractInsnNode insn : code) {
            if (insn instanceof FrameNode) return true;
            if (insn.getOpcode() >= 0) return false;
        }
        return false;
    }

    /** The frame locals on entry: the receiver, then each parameter as the verifier sees it. */
    private static Object[] argumentFrame(String owner, MethodNode method) {
        List<Object> locals = new ArrayList<>();
        if ((method.access & Opcodes.ACC_STATIC) == 0) locals.add(owner);
        for (Type type : Type.getArgumentTypes(method.desc)) {
            switch (type.getSort()) {
                case Type.BOOLEAN, Type.CHAR, Type.BYTE, Type.SHORT, Type.INT -> locals.add(Opcodes.INTEGER);
                case Type.FLOAT -> locals.add(Opcodes.FLOAT);
                case Type.LONG -> locals.add(Opcodes.LONG);
                case Type.DOUBLE -> locals.add(Opcodes.DOUBLE);
                case Type.ARRAY -> locals.add(type.getDescriptor());
                default -> locals.add(type.getInternalName());
            }
        }
        return locals.toArray();
    }
}
