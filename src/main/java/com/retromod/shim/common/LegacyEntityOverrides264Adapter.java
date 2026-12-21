/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.nio.charset.StandardCharsets;
import java.util.function.BiPredicate;
import java.util.function.Predicate;

/** Gives an old entity's fall damage, same-entity and consume sound overrides the 26.4 forms the game calls, and its calls of them and of the equip sound the new forms. */
public final class LegacyEntityOverrides264Adapter {

    /** Post-process flag: the host has 26.4's entity members. */
    public static final String FLAG = "legacy-entity-overrides-264";

    static final String ENTITY = "net/minecraft/world/entity/Entity";
    private static final String STATE = "Lnet/minecraft/world/level/block/state/BlockState;";
    private static final String POS = "Lnet/minecraft/core/BlockPos;";
    // checkFallDamage lost the vertical movement it took first.
    static final String FALL = "checkFallDamage";
    static final String OLD_FALL = "(DZ" + STATE + POS + ")V";
    static final String NEW_FALL = "(Z" + STATE + POS + ")V";
    // getEquipSound lost the stack and answers an optional sound; 26.4 made it final, so only calls change.
    static final String EQUIP = "getEquipSound";
    private static final String SLOT = "Lnet/minecraft/world/entity/EquipmentSlot;";
    private static final String EQUIPPABLE = "Lnet/minecraft/world/item/equipment/Equippable;";
    static final String OLD_EQUIP = "(" + SLOT + "Lnet/minecraft/world/item/ItemStack;" + EQUIPPABLE + ")Lnet/minecraft/core/Holder;";
    static final String NEW_EQUIP = "(" + SLOT + EQUIPPABLE + ")Ljava/util/Optional;";
    // is(entity) became isPartOfSameEntityGraph(entity), which also counts an entity's parts as itself.
    static final String SAME = "is";
    static final String SAME_DESC = "(L" + ENTITY + ";)Z";
    static final String NEW_SAME = "isPartOfSameEntityGraph";
    // An entity's consume sound override moved from an interface onto LivingEntity.
    static final String CONSUME_SOUND = RebuiltApiClasses.ROOT + "minecraft/world/item/component/LegacyOverrideConsumeSound";
    private static final String STACK = "Lnet/minecraft/world/item/ItemStack;";
    static final String OLD_CONSUME = "(" + STACK + ")Lnet/minecraft/sounds/SoundEvent;";
    static final String NEW_CONSUME = "(" + STACK + ")Ljava/util/Optional;";

    private LegacyEntityOverrides264Adapter() {}

    /** Post-remap pass; the original array when the flag is off or nothing changes. {@code inheritsFrom} proves a class's ancestry. */
    public static byte[] apply(byte[] classBytes, Predicate<String> flags, BiPredicate<String, String> inheritsFrom) {
        if (classBytes == null || !flags.test(FLAG) || !namesAnOldForm(classBytes)) return classBytes;
        ClassNode node = new ClassNode();
        new ClassReader(classBytes).accept(node, 0);
        int changes = convertCalls(node, inheritsFrom);
        // A mixin's members land on its target, and an interface is no entity.
        boolean bridgeable = !OldRenderShapes.isMixin(node) && (node.access & Opcodes.ACC_INTERFACE) == 0
                && inheritsFrom.test(node.name, ENTITY);
        if (bridgeable) changes += addBridges(node);
        if (changes == 0) return classBytes;
        // The added code never branches, so the class keeps its frames.
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    // Every old-form call on an entity takes the new form. A class that declares an old override gets a bridge, so a call
    // through the new form, virtual or super, still reaches that override.
    static int convertCalls(ClassNode node, BiPredicate<String, String> inheritsFrom) {
        int changes = 0;
        for (MethodNode method : node.methods) {
            if (method.instructions == null) continue;
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (!(insn instanceof MethodInsnNode call) || call.getOpcode() == Opcodes.INVOKESTATIC) continue;
                boolean fall = call.name.equals(FALL) && call.desc.equals(OLD_FALL);
                boolean equip = call.name.equals(EQUIP) && call.desc.equals(OLD_EQUIP);
                boolean same = call.name.equals(SAME) && call.desc.equals(SAME_DESC);
                if (!(fall || equip || same) || !isEntity(call.owner, inheritsFrom)) continue;
                if (fall) {
                    dropUnder(method, call, 3, Opcodes.POP2);
                    call.desc = NEW_FALL;
                } else if (equip) {
                    dropUnder(method, call, 1, Opcodes.POP);
                    call.desc = NEW_EQUIP;
                    // An old caller read no sound as null, which the optional's absence matches.
                    InsnList after = new InsnList();
                    after.add(new InsnNode(Opcodes.ACONST_NULL));
                    after.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "java/util/Optional", "orElse",
                            "(Ljava/lang/Object;)Ljava/lang/Object;", false));
                    after.add(new TypeInsnNode(Opcodes.CHECKCAST, "net/minecraft/core/Holder"));
                    method.instructions.insert(call, after);
                } else {
                    call.name = NEW_SAME;
                }
                changes++;
            }
        }
        return changes;
    }

    // Drops the argument under the top {@code kept} arguments: they go to fresh locals and come back after it is popped.
    private static void dropUnder(MethodNode method, MethodInsnNode call, int kept, int pop) {
        Type[] args = Type.getArgumentTypes(call.desc);
        InsnList save = new InsnList();
        InsnList restore = new InsnList();
        int slot = method.maxLocals;
        for (int i = 0; i < kept; i++) {
            Type arg = args[args.length - 1 - i];
            int store = arg.getOpcode(Opcodes.ISTORE);
            save.add(new VarInsnNode(store, slot));
            restore.insert(new VarInsnNode(arg.getOpcode(Opcodes.ILOAD), slot));
            slot += arg.getSize();
        }
        method.maxLocals = slot;
        save.add(new InsnNode(pop));
        save.add(restore);
        method.instructions.insertBefore(call, save);
    }

    private static boolean isEntity(String owner, BiPredicate<String, String> inheritsFrom) {
        return owner.equals(ENTITY) || inheritsFrom.test(owner, ENTITY);
    }

    // Each bridge calls the class's own old method non-virtually, so a subclass override that calls super cannot loop.
    static int addBridges(ClassNode node) {
        int added = 0;
        if (declaresConcrete(node, FALL, OLD_FALL) && !declares(node, FALL, NEW_FALL)) {
            // 26.3 passed the entity's vertical movement this tick, which its motion still holds when the game asks.
            MethodNode method = new MethodNode(Opcodes.ACC_PROTECTED, FALL, NEW_FALL, null, null);
            InsnList code = method.instructions;
            code.add(new VarInsnNode(Opcodes.ALOAD, 0));
            code.add(new VarInsnNode(Opcodes.ALOAD, 0));
            code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, ENTITY, "getDeltaMovement", "()Lnet/minecraft/world/phys/Vec3;", false));
            code.add(new FieldInsnNode(Opcodes.GETFIELD, "net/minecraft/world/phys/Vec3", "y", "D"));
            code.add(new VarInsnNode(Opcodes.ILOAD, 1));
            code.add(new VarInsnNode(Opcodes.ALOAD, 2));
            code.add(new VarInsnNode(Opcodes.ALOAD, 3));
            code.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, node.name, FALL, OLD_FALL, false));
            code.add(new InsnNode(Opcodes.RETURN));
            node.methods.add(method);
            added++;
        }
        if (declaresConcrete(node, SAME, SAME_DESC) && !declares(node, NEW_SAME, SAME_DESC)) {
            MethodNode method = new MethodNode(Opcodes.ACC_PUBLIC, NEW_SAME, SAME_DESC, null, null);
            InsnList code = method.instructions;
            code.add(new VarInsnNode(Opcodes.ALOAD, 0));
            code.add(new VarInsnNode(Opcodes.ALOAD, 1));
            code.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, node.name, SAME, SAME_DESC, false));
            code.add(new InsnNode(Opcodes.IRETURN));
            node.methods.add(method);
            added++;
        }
        if (node.interfaces.contains(CONSUME_SOUND) && declaresConcrete(node, "getConsumeSound", OLD_CONSUME)
                && !declares(node, "getConsumeSoundOverride", NEW_CONSUME)) {
            // The old override gave a sound event; 26.4 asks for an optional holder of one.
            MethodNode method = new MethodNode(Opcodes.ACC_PUBLIC, "getConsumeSoundOverride", NEW_CONSUME, null, null);
            InsnList code = method.instructions;
            code.add(new FieldInsnNode(Opcodes.GETSTATIC, "net/minecraft/core/registries/BuiltInRegistries", "SOUND_EVENT",
                    "Lnet/minecraft/core/Registry;"));
            code.add(new VarInsnNode(Opcodes.ALOAD, 0));
            code.add(new VarInsnNode(Opcodes.ALOAD, 1));
            code.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, node.name, "getConsumeSound", OLD_CONSUME, false));
            code.add(new MethodInsnNode(Opcodes.INVOKEINTERFACE, "net/minecraft/core/Registry", "wrapAsHolder",
                    "(Ljava/lang/Object;)Lnet/minecraft/core/Holder;", true));
            code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "java/util/Optional", "of", "(Ljava/lang/Object;)Ljava/util/Optional;", false));
            code.add(new InsnNode(Opcodes.ARETURN));
            node.methods.add(method);
            added++;
        }
        return added;
    }

    private static boolean declares(ClassNode node, String name, String desc) {
        for (MethodNode method : node.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) return true;
        }
        return false;
    }

    private static boolean declaresConcrete(ClassNode node, String name, String desc) {
        for (MethodNode method : node.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)
                    && (method.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_STATIC)) == 0) return true;
        }
        return false;
    }

    // A cheap check of the constant pool before the class is parsed.
    private static boolean namesAnOldForm(byte[] classBytes) {
        String pool = new String(classBytes, StandardCharsets.ISO_8859_1);
        return pool.contains(OLD_FALL) || pool.contains(OLD_EQUIP) || pool.contains(SAME_DESC) || pool.contains(CONSUME_SOUND);
    }
}
