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
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.BiPredicate;

/** Gives a 26.3 HUD layer or item extension class the 26.4 method NeoForge calls, which passes no delta tracker. */
public final class LegacyDroppedTrackerAdapter {

    /** Turned on by {@link LegacyNeoForgeTrackers264} on hosts whose calls dropped the tracker. */
    public static final String FLAG = "dropped-delta-tracker-264";
    static final String TRACKER = "Lnet/minecraft/client/DeltaTracker;";

    /** A method whose 26.4 form drops its trailing delta tracker. */
    record Dropped(String owner, String name, String oldDesc) {
        String newDesc() {
            return oldDesc.replace(TRACKER + ")", ")");
        }
    }

    static final List<Dropped> DROPPED = List.of(
            new Dropped(LegacyNeoForgeTrackers264.GUI_LAYER, "render", LegacyNeoForgeTrackers264.OLD_RENDER),
            new Dropped(LegacyNeoForgeTrackers264.ITEM_EXTENSIONS, "renderFirstPersonOverlay", LegacyNeoForgeTrackers264.OLD_OVERLAY));

    private LegacyDroppedTrackerAdapter() {}

    /** Applies to a transformed class when the tracker repair is on. */
    public static byte[] apply(byte[] classBytes) {
        if (classBytes == null || !new String(classBytes, StandardCharsets.ISO_8859_1).contains("DeltaTracker")) return classBytes;
        return apply(classBytes, RetromodTransformer::currentJarClassInheritsFrom);
    }

    static byte[] apply(byte[] classBytes, BiPredicate<String, String> inheritsFrom) {
        ClassNode node = new ClassNode();
        new ClassReader(classBytes).accept(node, 0);
        if ((node.access & Opcodes.ACC_INTERFACE) != 0 || node.name.startsWith(RebuiltApiClasses.ROOT)) return classBytes;
        boolean changed = false;
        for (Dropped dropped : DROPPED) {
            MethodNode old = find(node, dropped.name(), dropped.oldDesc());
            if (old == null || (old.access & Opcodes.ACC_STATIC) != 0 || find(node, dropped.name(), dropped.newDesc()) != null) continue;
            if (!inheritsFrom.test(node.name, dropped.owner())) continue;
            node.methods.add(bridge(node.name, dropped));
            changed = true;
        }
        if (!changed) return classBytes;
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    private static MethodNode find(ClassNode node, String name, String desc) {
        for (MethodNode method : node.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) return method;
        }
        return null;
    }

    // The new method passes its arguments and the frame's tracker on to the old one.
    private static MethodNode bridge(String owner, Dropped dropped) {
        MethodNode bridge = new MethodNode(Opcodes.ACC_PUBLIC, dropped.name(), dropped.newDesc(), null, null);
        bridge.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        int slot = 1;
        for (Type argument : Type.getArgumentTypes(dropped.newDesc())) {
            bridge.instructions.add(new VarInsnNode(argument.getOpcode(Opcodes.ILOAD), slot));
            slot += argument.getSize();
        }
        bridge.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, LegacyNeoForgeTrackers264.HELPER, "deltaTracker",
                "()" + TRACKER, false));
        bridge.instructions.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, owner, dropped.name(), dropped.oldDesc(), false));
        bridge.instructions.add(new InsnNode(Opcodes.RETURN));
        return bridge;
    }
}
