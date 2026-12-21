/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.FuzzyMethodResolver;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** Points an old invoker at the method the host replaced its target with, and converts the new result back. */
final class MixinRebuiltInvokers {

    private static final String INVOKER_DESC = "Lorg/spongepowered/asm/mixin/gen/Invoker;";
    private static final String LEGACY_BLOCK = "com/retromod/legacyapi/minecraft/world/level/block/";

    /** An invoker of {@code target.oldName oldDesc} the host lacks, the method that replaced it, and the call that converts its result. */
    record Rebind(String target, String oldName, String oldDesc, String newName, String newDesc, String[] convert) {}

    /**
     * 26.4 replaced {@code BlockBehaviour.getSoundType(BlockState)} with the protected {@code getSounds(BlockState)}, which
     * returns the key of a sound set. The old {@code SoundType} is already Retromod's stand-in in the mod, and
     * {@code LegacySoundTypes264.fromSounds} turns that key into it for the mod's own calls, so the invoker does the same.
     */
    static final List<Rebind> REBINDS = List.of(new Rebind("net/minecraft/world/level/block/state/BlockBehaviour", "getSoundType",
            "(Lnet/minecraft/world/level/block/state/BlockState;)L" + LEGACY_BLOCK + "LegacySoundType;",
            "getSounds", "(Lnet/minecraft/world/level/block/state/BlockState;)Ljava/util/Optional;",
            new String[] {LEGACY_BLOCK + "LegacySoundTypes264", "fromSounds", "(Ljava/util/Optional;)L" + LEGACY_BLOCK + "LegacySoundType;"}));

    private MixinRebuiltInvokers() {}

    /** Gives a matching invoker a body that calls a new invoker of the replacement, and returns that new invoker; else null. */
    static MethodNode rebind(String mixinName, MethodNode method, boolean visible, String target, String name,
            FuzzyMethodResolver host, Collection<String> converters) {
        if ((method.access & Opcodes.ACC_STATIC) != 0) return null;
        for (Rebind rebind : REBINDS) {
            if (!rebind.target().equals(target) || !rebind.oldName().equals(name) || !rebind.oldDesc().equals(method.desc)) continue;
            // Only a host that took the old method away and has the new one rebinds the invoker.
            if (host.hasMethod(target, rebind.oldName(), rebind.oldDesc()) || !host.hasMethod(target, rebind.newName(), rebind.newDesc())) {
                return null;
            }
            // The new invoker's name carries the mixin's, so two mods' accessors never ask for the same method on the target.
            String simple = mixinName.substring(mixinName.lastIndexOf('/') + 1).replaceAll("[^A-Za-z0-9_]", "_");
            MethodNode replacement = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT,
                    "retromod$" + rebind.newName() + "$" + simple, rebind.newDesc(), null, null);
            AnnotationNode annotation = new AnnotationNode(INVOKER_DESC);
            annotation.values = new ArrayList<>(List.of("value", rebind.newName()));
            if (visible) replacement.visibleAnnotations = new ArrayList<>(List.of(annotation));
            else replacement.invisibleAnnotations = new ArrayList<>(List.of(annotation));
            // Mixin merges this public synthetic body into the target and keeps each call's opcode, so the body calls the
            // invoker Mixin generates there as a class method; an interface call would throw IncompatibleClassChangeError.
            InsnList body = new InsnList();
            body.add(new VarInsnNode(Opcodes.ALOAD, 0));
            body.add(new TypeInsnNode(Opcodes.CHECKCAST, target));
            int slot = 1;
            for (Type argument : Type.getArgumentTypes(method.desc)) {
                body.add(new VarInsnNode(argument.getOpcode(Opcodes.ILOAD), slot));
                slot += argument.getSize();
            }
            body.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, target, replacement.name, replacement.desc, false));
            // Then the result is turned into the old type.
            body.add(new MethodInsnNode(Opcodes.INVOKESTATIC, rebind.convert()[0], rebind.convert()[1], rebind.convert()[2], false));
            body.add(new InsnNode(Opcodes.ARETURN));
            method.instructions = body;
            method.maxLocals = slot;
            method.maxStack = slot + 1;
            converters.add(rebind.convert()[0]);
            return replacement;
        }
        return null;
    }
}
