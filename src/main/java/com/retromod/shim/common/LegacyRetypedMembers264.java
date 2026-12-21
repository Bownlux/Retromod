/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.SyntheticEmbedder;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/** Host methods 26.4 kept by name but whose last parameter took a new type: old calls convert it, old overrides get the new form. */
public final class LegacyRetypedMembers264 {

    /** Post-process flag for the members every loader shares. */
    public static final String FLAG = "legacy-retyped-members-264";
    /** Post-process flag for NeoForge's boat hook, which only NeoForge 26.4's shim turns on. */
    public static final String NEOFORGE_FLAG = "legacy-retyped-members-264-neoforge";

    /** A static converter, as owner, name and descriptor. */
    record Converter(String owner, String name, String desc) {
        MethodInsnNode call() {
            return new MethodInsnNode(Opcodes.INVOKESTATIC, owner, name, desc, false);
        }
    }

    /**
     * One retyped member: calls of {@code oldDesc} convert their last argument with {@code toHost}, and a class that
     * declares {@code oldDesc} gets {@code newDesc}, converting back with {@code toOld}.
     */
    record Retype(String flag, String name, String oldDesc, String newDesc, Converter toHost, Converter toOld) {}

    private static final String SOUND_TYPE = RebuiltApiClasses.ROOT + "minecraft/world/level/block/LegacySoundType";
    private static final String SOUND_SET = "net/minecraft/world/level/block/sounds/BlockSoundSet";
    private static final String SOUNDS = RebuiltApiClasses.ROOT + "minecraft/world/level/block/LegacySoundSetConversions";
    private static final String FLUID_TYPE = RebuiltApiClasses.ROOT + "neoforge/fluids/LegacyFluidType";
    private static final String FLUID_TYPES = RebuiltApiClasses.ROOT + "neoforge/fluids/LegacyFluidTypes";
    static final String FLUID_HOLDERS = RebuiltApiClasses.ROOT + "neoforge/fluids/LegacyFluidHolders264";
    private static final String FLUID_STATE = "net/minecraft/world/level/material/FluidState";
    private static final String HOLDER = "net/minecraft/core/Holder";

    static final List<Retype> RETYPES = List.of(
            // A horse's gallop sound takes 26.4's sound set; Naturalist's zebra overrides it and calls super.
            new Retype(FLAG, "playGallopSound",
                    "(L" + SOUND_TYPE + ";)V", "(L" + SOUND_SET + ";)V",
                    new Converter(SOUNDS, "toSet", "(L" + SOUND_TYPE + ";)L" + SOUND_SET + ";"),
                    new Converter(SOUNDS, "toType", "(L" + SOUND_SET + ";)L" + SOUND_TYPE + ";")),
            // NeoForge's boat hook names the fluid by holder; the fluid state form comes first, so it serves a class with both.
            new Retype(NEOFORGE_FLAG, "canBoatInFluid", "(L" + FLUID_STATE + ";)Z", "(L" + HOLDER + ";)Z",
                    new Converter(FLUID_HOLDERS, "holder", "(L" + FLUID_STATE + ";)L" + HOLDER + ";"),
                    new Converter(FLUID_HOLDERS, "state", "(L" + HOLDER + ";)L" + FLUID_STATE + ";")),
            new Retype(NEOFORGE_FLAG, "canBoatInFluid", "(L" + FLUID_TYPE + ";)Z", "(L" + HOLDER + ";)Z",
                    new Converter(FLUID_TYPES, "holderOf", "(L" + FLUID_TYPE + ";)L" + HOLDER + ";"),
                    new Converter(FLUID_TYPES, "forHolder", "(L" + HOLDER + ";)L" + FLUID_TYPE + ";")));

    private LegacyRetypedMembers264() {}

    /** Turns on the members every loader shares and registers their converters. */
    static void register(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, SOUNDS);
        t.enablePostProcess(FLAG);
    }

    /** Turns on NeoForge's boat hook; NeoForge 26.4's shim calls this. */
    public static void registerNeoForge(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, FLUID_HOLDERS);
        t.enablePostProcess(NEOFORGE_FLAG);
    }

    /** Post-remap pass over a mod class; the original array when nothing changes. */
    public static byte[] apply(byte[] classBytes, Predicate<String> enabled) {
        if (classBytes == null) return null;
        List<Retype> active = RETYPES.stream().filter(r -> enabled.test(r.flag())).filter(r -> names(classBytes, r)).toList();
        if (active.isEmpty()) return classBytes;
        ClassNode node = new ClassNode();
        new ClassReader(classBytes).accept(node, 0);
        // Retromod's own rebuilt classes already take the new form; its test mods live under com/retromod too, as mods.
        if (SyntheticEmbedder.isRetromodClass(node.name)) return classBytes;
        int changes = convertCalls(node, active);
        // A mixin's members land on its target, which has the new form already.
        if (!OldRenderShapes.isMixin(node)) changes += addBridges(node, active);
        if (changes == 0) return classBytes;
        // A converter takes and leaves one value where the old argument was, so the existing frames stay right.
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    // The name and the old descriptor are both specific to these members, so any owner counts: a call through a mod's
    // own class reaches its override through the bridge below.
    private static int convertCalls(ClassNode node, List<Retype> active) {
        int changes = 0;
        for (MethodNode method : node.methods) {
            if (method.instructions == null) continue;
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (!(insn instanceof MethodInsnNode call) || call.getOpcode() == Opcodes.INVOKESTATIC) continue;
                // A non-virtual call to the class's own method is a bridge's, or a private method's, never the host's.
                if (call.getOpcode() == Opcodes.INVOKESPECIAL && call.owner.equals(node.name)) continue;
                for (Retype retype : active) {
                    if (!call.name.equals(retype.name()) || !call.desc.equals(retype.oldDesc())) continue;
                    method.instructions.insertBefore(call, retype.toHost().call());
                    call.desc = retype.newDesc();
                    changes++;
                    break;
                }
            }
        }
        return changes;
    }

    // The bridge calls the class's own old method non-virtually, so a subclass override that calls super cannot loop.
    // The name and old descriptor are specific to these members, so a bridge in any other class is simply never called.
    private static int addBridges(ClassNode node, List<Retype> active) {
        if ((node.access & Opcodes.ACC_INTERFACE) != 0 || node.superName == null) return 0;
        Set<String> bridged = new HashSet<>();
        int added = 0;
        for (Retype retype : active) {
            String key = retype.name() + retype.newDesc();
            if (bridged.contains(key) || !declaresConcrete(node, retype.name(), retype.oldDesc())) continue;
            if (declares(node, retype.name(), retype.newDesc())) continue;
            node.methods.add(bridge(node, retype));
            bridged.add(key);
            added++;
        }
        return added;
    }

    private static MethodNode bridge(ClassNode node, Retype retype) {
        // Public overrides the game's protected method as well as a public one.
        MethodNode method = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_SYNTHETIC, retype.name(), retype.newDesc(), null, null);
        method.visitCode();
        method.visitVarInsn(Opcodes.ALOAD, 0);
        Type[] arguments = Type.getArgumentTypes(retype.newDesc());
        int slot = 1;
        for (Type argument : arguments) {
            method.visitVarInsn(argument.getOpcode(Opcodes.ILOAD), slot);
            slot += argument.getSize();
        }
        retype.toOld().call().accept(method);
        method.visitMethodInsn(Opcodes.INVOKESPECIAL, node.name, retype.name(), retype.oldDesc(), false);
        method.visitInsn(Type.getReturnType(retype.newDesc()).getOpcode(Opcodes.IRETURN));
        method.visitMaxs(0, 0);
        method.visitEnd();
        return method;
    }

    // A quick text check, so most classes are never parsed.
    private static boolean names(byte[] bytes, Retype retype) {
        String text = new String(bytes, StandardCharsets.ISO_8859_1);
        return text.contains(retype.name()) && text.contains(retype.oldDesc());
    }

    private static boolean declaresConcrete(ClassNode node, String name, String desc) {
        return node.methods.stream().anyMatch(m -> m.name.equals(name) && m.desc.equals(desc)
                && (m.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_STATIC)) == 0);
    }

    private static boolean declares(ClassNode node, String name, String desc) {
        return node.methods.stream().anyMatch(m -> m.name.equals(name) && m.desc.equals(desc));
    }
}
