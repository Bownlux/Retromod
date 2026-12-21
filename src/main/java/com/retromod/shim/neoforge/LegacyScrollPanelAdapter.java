/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import com.retromod.core.RetromodTransformer;
import com.retromod.shim.common.RebuiltApiClasses;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.Function;

/** Gives a 26.3 subclass of NeoForge's scroll panel the 26.4 draw methods, which dropped the mouse and tick arguments. */
public final class LegacyScrollPanelAdapter {

    /** Turned on by {@link LegacyNeoForgeGui264} on NeoForge 26.4. */
    public static final String FLAG = "scroll-panel-264";
    static final String SCROLL_PANEL = "net/neoforged/neoforge/client/gui/widget/ScrollPanel";
    private static final String GUI = "net/minecraft/client/gui/GuiGraphicsExtractor";
    private static final String G = "L" + GUI + ";";

    /** A panel method whose 26.4 form keeps only its leading arguments; each dropped one is read back from the extractor. */
    record Dropped(String name, String oldDesc, String newDesc, List<String> readers) {}

    // The mouse position and frame time the 26.4 extractor holds, in the order the old methods took them.
    static final List<Dropped> DROPPED = List.of(
            new Dropped("extractRenderState", "(" + G + "IIF)V", "(" + G + ")V", List.of("mouseX", "mouseY", "partialTicks")),
            new Dropped("drawBackground", "(" + G + "F)V", "(" + G + ")V", List.of("partialTicks")),
            new Dropped("drawPanel", "(" + G + "IIII)V", "(" + G + "II)V", List.of("mouseX", "mouseY")));

    private LegacyScrollPanelAdapter() {}

    /** Applies to a transformed class when the scroll panel repair is on. */
    public static byte[] apply(byte[] classBytes) {
        if (classBytes == null || !new String(classBytes, StandardCharsets.ISO_8859_1).contains(G)) return classBytes;
        return apply(classBytes, RetromodTransformer::currentJarClassInheritsFrom, RetromodTransformer::readCurrentJarClassForAdapter);
    }

    static byte[] apply(byte[] classBytes, BiPredicate<String, String> inheritsFrom, Function<String, byte[]> jarClasses) {
        ClassNode node = new ClassNode();
        new ClassReader(classBytes).accept(node, 0);
        if ((node.access & Opcodes.ACC_INTERFACE) != 0 || node.name.startsWith(RebuiltApiClasses.ROOT)) return classBytes;
        int changes = rewriteCalls(node, inheritsFrom, jarClasses);
        if (inheritsFrom.test(node.name, SCROLL_PANEL)) changes += addBridges(node);
        if (changes == 0) return classBytes;
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    // A call that reaches the panel's own old method, such as an override's super call, drops the arguments 26.4 reads itself.
    private static int rewriteCalls(ClassNode node, BiPredicate<String, String> inheritsFrom, Function<String, byte[]> jarClasses) {
        int changes = 0;
        for (MethodNode method : node.methods) {
            if (method.instructions == null) continue;
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (!(insn instanceof MethodInsnNode call) || call.getOpcode() == Opcodes.INVOKESTATIC) continue;
                Dropped dropped = dropped(call.name, call.desc);
                if (dropped == null || !reachesPanel(call.owner, dropped, node, inheritsFrom, jarClasses)) continue;
                InsnList pops = new InsnList();
                for (int i = 0; i < dropped.readers().size(); i++) pops.add(new InsnNode(Opcodes.POP));
                method.instructions.insertBefore(call, pops);
                call.desc = dropped.newDesc();
                changes++;
            }
        }
        return changes;
    }

    // Whether the call ends at the panel's method: no mod class between the owner and the panel declares it.
    private static boolean reachesPanel(String owner, Dropped dropped, ClassNode self, BiPredicate<String, String> inheritsFrom,
            Function<String, byte[]> jarClasses) {
        String current = owner;
        for (int depth = 0; current != null && depth < 32; depth++) {
            if (current.equals(SCROLL_PANEL)) return true;
            ClassNode level = current.equals(self.name) ? self : read(current, jarClasses);
            if (level == null) return false;
            if (declares(level, dropped.name(), dropped.oldDesc())) return false;
            current = level.superName;
        }
        return false;
    }

    // An override of an old method gets the 26.4 one, which calls it with the extractor's mouse and frame time.
    private static int addBridges(ClassNode node) {
        List<MethodNode> bridges = new ArrayList<>();
        for (Dropped dropped : DROPPED) {
            MethodNode old = find(node, dropped.name(), dropped.oldDesc());
            if (old == null || (old.access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE | Opcodes.ACC_ABSTRACT)) != 0) continue;
            // The vanilla GUI repair may already have given the class the 26.4 render method.
            if (find(node, dropped.name(), dropped.newDesc()) != null) continue;
            bridges.add(bridge(node.name, old, dropped));
        }
        node.methods.addAll(bridges);
        return bridges.size();
    }

    private static MethodNode bridge(String owner, MethodNode old, Dropped dropped) {
        MethodNode bridge = new MethodNode(old.access & (Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED), dropped.name(),
                dropped.newDesc(), null, null);
        InsnList code = bridge.instructions;
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        int slot = 1;
        for (Type argument : Type.getArgumentTypes(dropped.newDesc())) {
            code.add(new VarInsnNode(argument.getOpcode(Opcodes.ILOAD), slot));
            slot += argument.getSize();
        }
        for (String reader : dropped.readers()) {
            code.add(new VarInsnNode(Opcodes.ALOAD, 1));
            code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, GUI, reader, reader.equals("partialTicks") ? "()F" : "()I", false));
        }
        code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, owner, old.name, old.desc, false));
        code.add(new InsnNode(Opcodes.RETURN));
        return bridge;
    }

    private static Dropped dropped(String name, String desc) {
        for (Dropped dropped : DROPPED) {
            if (dropped.name().equals(name) && dropped.oldDesc().equals(desc)) return dropped;
        }
        return null;
    }

    private static ClassNode read(String name, Function<String, byte[]> jarClasses) {
        byte[] bytes = jarClasses.apply(name);
        if (bytes == null) return null;
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return node;
    }

    private static MethodNode find(ClassNode node, String name, String desc) {
        for (MethodNode method : node.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) return method;
        }
        return null;
    }

    private static boolean declares(ClassNode node, String name, String desc) {
        return find(node, name, desc) != null;
    }
}
