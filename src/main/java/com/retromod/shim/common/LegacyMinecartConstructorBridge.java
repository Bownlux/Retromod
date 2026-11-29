/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.core.SyntheticEmbedder;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

/** Keeps an old container minecart's {@code super(type, x, y, z, level)} working after 1.21.2 dropped that constructor. */
public final class LegacyMinecartConstructorBridge {

    /** AbstractMinecartContainer's constructors and AbstractMinecart's setInitialPos in one set of names. */
    record Names(String flag, String container, String cart, String entityType, String level, String setInitialPos) {
        String oldDesc() {
            return "(L" + entityType + ";DDDL" + level + ";)V";
        }

        String newDesc() {
            return "(L" + entityType + ";L" + level + ";)V";
        }
    }

    private static final String ENTITY_TYPE = "net/minecraft/world/entity/EntityType";
    private static final String LEVEL = "net/minecraft/world/level/Level";
    // 26.1 moved the carts into the minecart package; 1.21.2 to 1.21.11 keep them one package up.
    static final Names MOJANG = new Names("legacyMinecartConstructor.mojang",
            "net/minecraft/world/entity/vehicle/minecart/AbstractMinecartContainer",
            "net/minecraft/world/entity/vehicle/minecart/AbstractMinecart", ENTITY_TYPE, LEVEL, "setInitialPos");
    static final Names MOJANG_1212 = new Names("legacyMinecartConstructor.mojang1212",
            "net/minecraft/world/entity/vehicle/AbstractMinecartContainer",
            "net/minecraft/world/entity/vehicle/AbstractMinecart", ENTITY_TYPE, LEVEL, "setInitialPos");
    // A Fabric host from 1.21.2 to 1.21.11 runs intermediary names; checked against the 1.21.1 and 1.21.11 tables.
    static final Names INTERMEDIARY = new Names("legacyMinecartConstructor.intermediary", "net/minecraft/class_1693",
            "net/minecraft/class_1688", "net/minecraft/class_1299", "net/minecraft/class_1937", "method_64275");
    private static final List<Names> ALL = List.of(MOJANG, MOJANG_1212, INTERMEDIARY);

    private LegacyMinecartConstructorBridge() {}

    /** Turns the repair on for whichever Mojang-named host lacks the old constructor; offline, the target version decides. */
    public static void register(RetromodTransformer t) {
        boolean offline = true;
        for (Names names : List.of(MOJANG, MOJANG_1212)) {
            ClassNode container = ClassResourceInspector.read(names.container());
            if (container == null) continue;
            offline = false;
            if (lostOldConstructor(container, names)) t.enablePostProcess(names.flag());
        }
        if (offline && RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, "1.21.2") >= 0) {
            t.enablePostProcess(MOJANG.flag());
            t.enablePostProcess(MOJANG_1212.flag());
        }
    }

    /** The same repair in intermediary names, for Fabric hosts 1.21.2 to 1.21.11. */
    public static void registerIntermediary(RetromodTransformer t) {
        ClassNode container = ClassResourceInspector.read(INTERMEDIARY.container());
        boolean lost = container == null
                ? RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, "1.21.2") >= 0
                : lostOldConstructor(container, INTERMEDIARY);
        if (lost) t.enablePostProcess(INTERMEDIARY.flag());
    }

    static boolean lostOldConstructor(ClassNode container, Names names) {
        boolean hasOld = false;
        boolean hasNew = false;
        for (MethodNode method : container.methods) {
            if (!method.name.equals("<init>")) continue;
            hasOld |= method.desc.equals(names.oldDesc());
            hasNew |= method.desc.equals(names.newDesc());
        }
        return !hasOld && hasNew;
    }

    /** Rewrites each old super call in a container minecart subclass, or returns the bytes as given. */
    public static byte[] apply(byte[] classBytes, Set<String> flags) {
        if (classBytes == null) return null;
        Names names = null;
        for (Names candidate : ALL) {
            if (flags.contains(candidate.flag())
                    && StaticFieldIdStamper.containsBytes(classBytes, candidate.container().getBytes(StandardCharsets.ISO_8859_1))) {
                names = candidate;
                break;
            }
        }
        if (names == null) return classBytes;
        ClassNode node = new ClassNode();
        try {
            new ClassReader(classBytes).accept(node, 0);
        } catch (RuntimeException unreadable) {
            return classBytes;
        }
        // Only a direct subclass makes this super call; Minecraft's own classes and mixins are left alone.
        if (!names.container().equals(node.superName) || SyntheticEmbedder.isRetromodClass(node.name)
                || node.name.startsWith("net/minecraft/") || StaticFieldIdStamper.isMixin(node)) {
            return classBytes;
        }
        int changed = 0;
        for (MethodNode method : node.methods) {
            if (!method.name.equals("<init>")) continue;
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (insn instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKESPECIAL
                        && call.owner.equals(names.container()) && call.name.equals("<init>")
                        && call.desc.equals(names.oldDesc())) {
                    placeAfterSuper(method, call, names);
                    changed++;
                }
            }
        }
        if (changed == 0) return classBytes;
        // The added code is straight-line around the call and its locals die there, so the existing frames still hold.
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    /**
     * {@code super(type, x, y, z, level)} becomes {@code super(type, level)} and then {@code setInitialPos(x, y, z)},
     * which is what the old constructor did: it built the cart, then placed it and its previous position.
     */
    private static void placeAfterSuper(MethodNode method, MethodInsnNode call, Names names) {
        // The receiver is still uninitialized, so the position waits in spare locals while the call is made.
        int level = method.maxLocals;
        int z = level + 1;
        int y = z + 2;
        int x = y + 2;
        method.maxLocals = x + 2;
        InsnList before = new InsnList();
        before.add(new VarInsnNode(Opcodes.ASTORE, level));
        before.add(new VarInsnNode(Opcodes.DSTORE, z));
        before.add(new VarInsnNode(Opcodes.DSTORE, y));
        before.add(new VarInsnNode(Opcodes.DSTORE, x));
        before.add(new VarInsnNode(Opcodes.ALOAD, level));
        method.instructions.insertBefore(call, before);
        call.desc = names.newDesc();
        // Once the call returns, local 0 is the built cart.
        InsnList after = new InsnList();
        after.add(new VarInsnNode(Opcodes.ALOAD, 0));
        after.add(new VarInsnNode(Opcodes.DLOAD, x));
        after.add(new VarInsnNode(Opcodes.DLOAD, y));
        after.add(new VarInsnNode(Opcodes.DLOAD, z));
        after.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, names.cart(), names.setInitialPos(), "(DDD)V", false));
        method.instructions.insert(call, after);
    }
}
