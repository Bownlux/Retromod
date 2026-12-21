/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.SyntheticEmbedder;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Predicate;

/** Gives a mod class that implements a hook NeoForge 26.4.0.34 renamed or reshaped the form those builds call, and fixes its calls. */
public final class LegacyNeoForgeBeta34Overrides {

    /** Fire hooks: getFlammability and getFireSpreadSpeed became getBurnOdds and getIgniteOdds. */
    public static final String FIRE = "neoforge-beta34-fire";
    /** onNeighborChange went; a neighbor's signal change now reaches handlesAnalogSignal. */
    public static final String NEIGHBOR = "neoforge-beta34-neighbor";
    /** applyForgeHandTransform became applyCustomHandTransform. */
    public static final String HAND = "neoforge-beta34-hand";
    /** colorAsStack takes any fluid instance. */
    public static final String TINT = "neoforge-beta34-tint";
    /** getCreatorModId lost its registries argument. */
    public static final String CREATOR = "neoforge-beta34-creator";
    /** An item decorator's render became extractMainDecorations. */
    public static final String DECORATOR = "neoforge-beta34-decorator";
    /** A rail's getRailDirection became getRailShape. */
    public static final String RAIL = "neoforge-beta34-rail";
    static final List<String> FLAGS = List.of(FIRE, NEIGHBOR, HAND, TINT, CREATOR, DECORATOR, RAIL);

    static final String BLOCK = "net/minecraft/world/level/block/Block";
    static final String BLOCK_STATE = "Lnet/minecraft/world/level/block/state/BlockState;";
    static final String LEVEL_READER = "Lnet/minecraft/world/level/LevelReader;";
    static final String POS = "Lnet/minecraft/core/BlockPos;";
    static final String DIRECTION = "Lnet/minecraft/core/Direction;";
    static final String OLD_NEIGHBOR = "(" + BLOCK_STATE + LEVEL_READER + POS + POS + ")V";
    static final String ANALOG = "(" + BLOCK_STATE + LEVEL_READER + POS + DIRECTION + "Z)Z";
    static final String DECORATE_OLD = "(" + LegacyNeoForgeBeta34.DECORATE_ARGS + ")Z";
    static final String DECORATE_NEW = "(" + LegacyNeoForgeBeta34.DECORATE_ARGS + ")V";
    static final String FLUID_STACK = "net/neoforged/neoforge/fluids/FluidStack";

    // Strings whose presence lets a class skip the full read.
    private static final List<String> NEEDLES = List.of("getFlammability", "getFireSpreadSpeed", "onNeighborChange",
            "applyForgeHandTransform", "colorAsStack", "getCreatorModId", "net/neoforged/neoforge/client/IItemDecorator", "getRailDirection");

    private LegacyNeoForgeBeta34Overrides() {}

    /** Post-remap pass for a mod class; the original array when nothing changes. */
    public static byte[] apply(byte[] classBytes, Predicate<String> enabled) {
        return apply(classBytes, enabled, RetromodTransformer::currentJarClassInheritsFrom,
                RetromodTransformer::readJarOrLibraryClassRemapped);
    }

    /** The same with the hierarchy proof and the jar's own classes given, for tests. */
    static byte[] apply(byte[] classBytes, Predicate<String> enabled, BiPredicate<String, String> inheritsFrom,
            Function<String, byte[]> jarClass) {
        if (classBytes == null || FLAGS.stream().noneMatch(enabled)) return classBytes;
        String text = new String(classBytes, StandardCharsets.ISO_8859_1);
        if (NEEDLES.stream().noneMatch(text::contains)) return classBytes;
        ClassNode node = new ClassNode();
        new ClassReader(classBytes).accept(node, 0);
        // Retromod's own classes are written for the host already.
        if (SyntheticEmbedder.isRetromodClass(node.name)) return classBytes;
        int changes = 0;
        if (enabled.test(NEIGHBOR)) changes += convertNeighborCalls(node, inheritsFrom, jarClass);
        if (enabled.test(CREATOR)) changes += convertCreatorCalls(node);
        // A mixin's members land on its target, which the bridges below cannot follow.
        boolean bridgeable = (node.access & Opcodes.ACC_INTERFACE) == 0 && !isMixin(node);
        if (bridgeable) changes += addBridges(node, enabled, inheritsFrom, jarClass);
        if (changes == 0) return classBytes;
        // Each change keeps straight-line code or brings its own frame, so the class's frames stay right.
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    // A super call to a host block's onNeighborChange ran NeoForge's empty default; any other host call asked the block.
    private static int convertNeighborCalls(ClassNode node, BiPredicate<String, String> inheritsFrom, Function<String, byte[]> jarClass) {
        int changes = 0;
        for (MethodNode method : node.methods) {
            if (method.instructions == null) continue;
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (!(insn instanceof MethodInsnNode call) || call.getOpcode() == Opcodes.INVOKESTATIC
                        || !call.name.equals("onNeighborChange") || !call.desc.equals(OLD_NEIGHBOR)) {
                    continue;
                }
                // The mod's own class, or one above it in the jar, still declares the method it calls.
                if (declaredInJar(call.owner, jarClass)) continue;
                if (!isHostOwner(call.owner) && !inheritsFrom.test(call.owner, BLOCK)) continue;
                if (call.getOpcode() == Opcodes.INVOKESPECIAL) {
                    InsnList pops = new InsnList();
                    for (int i = 0; i < 5; i++) pops.add(new InsnNode(Opcodes.POP));
                    method.instructions.insertBefore(call, pops);
                    method.instructions.remove(call);
                } else {
                    method.instructions.set(call, new MethodInsnNode(Opcodes.INVOKESTATIC, LegacyNeoForgeBeta34.HELPER,
                            "neighborChanged", "(L" + BLOCK + ";" + OLD_NEIGHBOR.substring(1), false));
                }
                changes++;
            }
        }
        return changes;
    }

    // getCreatorModId(registries, stack) becomes getCreatorModId(stack) with the same call kind, so a super call stays one.
    private static int convertCreatorCalls(ClassNode node) {
        int changes = 0;
        for (MethodNode method : node.methods) {
            if (method.instructions == null) continue;
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (!(insn instanceof MethodInsnNode call) || call.getOpcode() == Opcodes.INVOKESTATIC
                        || !call.name.equals("getCreatorModId") || !call.desc.equals(LegacyNeoForgeBeta34.OLD_CREATOR)) {
                    continue;
                }
                // The registries sit under the stack; the swap brings them up to be dropped.
                method.instructions.insertBefore(call, new InsnNode(Opcodes.SWAP));
                method.instructions.insertBefore(call, new InsnNode(Opcodes.POP));
                call.desc = LegacyNeoForgeBeta34.NEW_CREATOR;
                changes++;
            }
        }
        return changes;
    }

    // Each bridge calls the class's own old method non-virtually, so a subclass whose override calls super cannot loop.
    private static int addBridges(ClassNode node, Predicate<String> enabled, BiPredicate<String, String> inheritsFrom,
            Function<String, byte[]> jarClass) {
        int added = 0;
        if (enabled.test(FIRE) && declaresAny(node, LegacyNeoForgeBeta34.FIRE_RENAMES.keySet(), LegacyNeoForgeBeta34.BLOCK_FIRE)
                && inheritsFrom.test(node.name, BLOCK)) {
            for (Map.Entry<String, String> rename : LegacyNeoForgeBeta34.FIRE_RENAMES.entrySet()) {
                added += renameBridge(node, rename.getKey(), rename.getValue(), LegacyNeoForgeBeta34.BLOCK_FIRE);
            }
        }
        if (enabled.test(HAND) && declaresConcrete(node, "applyForgeHandTransform", LegacyNeoForgeBeta34.HAND_TRANSFORM)
                && inheritsFrom.test(node.name, LegacyNeoForgeBeta34.ITEM_EXTENSIONS)) {
            added += renameBridge(node, "applyForgeHandTransform", "applyCustomHandTransform", LegacyNeoForgeBeta34.HAND_TRANSFORM);
        }
        // One bridge per chain, in the first jar class that declares the hook; it reaches a subclass's override virtually.
        if (enabled.test(NEIGHBOR) && declaresConcrete(node, "onNeighborChange", OLD_NEIGHBOR)
                && !declares(node, "handlesAnalogSignal", ANALOG) && !declaredInJar(node.superName, jarClass)
                && inheritsFrom.test(node.name, BLOCK)) {
            node.methods.add(analogBridge(node));
            added++;
        }
        if (enabled.test(TINT) && declaresConcrete(node, "colorAsStack", LegacyNeoForgeBeta34.OLD_TINT)
                && !declares(node, "colorAsStack", LegacyNeoForgeBeta34.NEW_TINT) && inheritsFrom.test(node.name, LegacyNeoForgeBeta34.FLUID_TINT)) {
            node.methods.add(tintBridge(node));
            added++;
        }
        if (enabled.test(CREATOR) && declaresConcrete(node, "getCreatorModId", LegacyNeoForgeBeta34.OLD_CREATOR)
                && !declares(node, "getCreatorModId", LegacyNeoForgeBeta34.NEW_CREATOR) && inheritsFrom.test(node.name, LegacyNeoForgeBeta34.ITEM)) {
            node.methods.add(creatorBridge(node));
            added++;
        }
        if (enabled.test(DECORATOR) && declaresConcrete(node, "render", DECORATE_OLD)
                && inheritsFrom.test(node.name, LegacyNeoForgeBeta34.DECORATOR)) {
            added += renameBridge(node, "render", "extractMainDecorations", DECORATE_OLD, DECORATE_NEW);
        }
        if (enabled.test(RAIL) && declaresConcrete(node, "getRailDirection", LegacyNeoForgeBeta34.RAIL_SHAPE)
                && (inheritsFrom.test(node.name, LegacyNeoForgeBeta34.BASE_RAIL)
                        || inheritsFrom.test(node.name, LegacyNeoForgeBeta34.RAIL_EXTENSION))) {
            added += renameBridge(node, "getRailDirection", "getRailShape", LegacyNeoForgeBeta34.RAIL_SHAPE);
        }
        return added;
    }

    private static int renameBridge(ClassNode node, String oldName, String newName, String desc) {
        return renameBridge(node, oldName, newName, desc, desc);
    }

    // newName(args) { return this.oldName(args); } called non-virtually; a void new form drops the old result.
    private static int renameBridge(ClassNode node, String oldName, String newName, String oldDesc, String newDesc) {
        if (!declaresConcrete(node, oldName, oldDesc) || declares(node, newName, newDesc)) return 0;
        MethodNode bridge = new MethodNode(Opcodes.ACC_PUBLIC, newName, newDesc, null, null);
        bridge.visitCode();
        loadArguments(bridge, oldDesc);
        bridge.visitMethodInsn(Opcodes.INVOKESPECIAL, node.name, oldName, oldDesc, false);
        Type oldReturn = Type.getReturnType(oldDesc);
        Type newReturn = Type.getReturnType(newDesc);
        if (newReturn.getSort() == Type.VOID && oldReturn.getSort() != Type.VOID) {
            bridge.visitInsn(oldReturn.getSize() == 2 ? Opcodes.POP2 : Opcodes.POP);
        }
        bridge.visitInsn(newReturn.getOpcode(Opcodes.IRETURN));
        bridge.visitMaxs(0, 0);
        bridge.visitEnd();
        node.methods.add(bridge);
        return 1;
    }

    // handlesAnalogSignal(state, level, signalPos, side, indirect): a direct neighbor's change reaches the old hook first, as
    // 26.4.0.0's Level called it on every neighbor; the host's answer follows. The hook is called virtually, as the state
    // called it, so a subclass's override runs and its super call reaches this class.
    private static MethodNode analogBridge(ClassNode node) {
        MethodNode bridge = new MethodNode(Opcodes.ACC_PUBLIC, "handlesAnalogSignal", ANALOG, null, null);
        bridge.visitCode();
        Label after = new Label();
        bridge.visitVarInsn(Opcodes.ILOAD, 5);
        bridge.visitJumpInsn(Opcodes.IFNE, after);
        bridge.visitVarInsn(Opcodes.ALOAD, 0);
        bridge.visitVarInsn(Opcodes.ALOAD, 1);
        bridge.visitVarInsn(Opcodes.ALOAD, 2);
        // The host passes the changed block's position and this block's side facing it, so this block sits one step
        // the other way; the old hook took this block's position first and the changed block's second.
        bridge.visitVarInsn(Opcodes.ALOAD, 3);
        bridge.visitVarInsn(Opcodes.ALOAD, 4);
        bridge.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "net/minecraft/core/Direction", "getOpposite", "()" + DIRECTION, false);
        bridge.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "net/minecraft/core/BlockPos", "relative", "(" + DIRECTION + ")" + POS, false);
        bridge.visitVarInsn(Opcodes.ALOAD, 3);
        bridge.visitMethodInsn(Opcodes.INVOKEVIRTUAL, node.name, "onNeighborChange", OLD_NEIGHBOR, false);
        bridge.visitLabel(after);
        bridge.visitFrame(Opcodes.F_SAME, 0, null, 0, null);
        loadArguments(bridge, ANALOG);
        bridge.visitMethodInsn(Opcodes.INVOKESPECIAL, node.superName, "handlesAnalogSignal", ANALOG, false);
        bridge.visitInsn(Opcodes.IRETURN);
        bridge.visitMaxs(0, 0);
        bridge.visitEnd();
        return bridge;
    }

    // colorAsStack(instance): the old override for a fluid stack, which is all 26.4.0.0 passed; another instance gets the
    // tint of its fluid's default state, as NeoForge's own default does.
    private static MethodNode tintBridge(ClassNode node) {
        MethodNode bridge = new MethodNode(Opcodes.ACC_PUBLIC, "colorAsStack", LegacyNeoForgeBeta34.NEW_TINT, null, null);
        bridge.visitCode();
        Label other = new Label();
        bridge.visitVarInsn(Opcodes.ALOAD, 1);
        bridge.visitTypeInsn(Opcodes.INSTANCEOF, FLUID_STACK);
        bridge.visitJumpInsn(Opcodes.IFEQ, other);
        bridge.visitVarInsn(Opcodes.ALOAD, 0);
        bridge.visitVarInsn(Opcodes.ALOAD, 1);
        bridge.visitTypeInsn(Opcodes.CHECKCAST, FLUID_STACK);
        bridge.visitMethodInsn(Opcodes.INVOKESPECIAL, node.name, "colorAsStack", LegacyNeoForgeBeta34.OLD_TINT, false);
        bridge.visitInsn(Opcodes.IRETURN);
        bridge.visitLabel(other);
        bridge.visitFrame(Opcodes.F_SAME, 0, null, 0, null);
        bridge.visitVarInsn(Opcodes.ALOAD, 0);
        bridge.visitVarInsn(Opcodes.ALOAD, 1);
        bridge.visitMethodInsn(Opcodes.INVOKEINTERFACE, "net/minecraft/core/TypedInstance", "typeHolder", "()Lnet/minecraft/core/Holder;", true);
        bridge.visitMethodInsn(Opcodes.INVOKEINTERFACE, "net/minecraft/core/Holder", "value", "()Ljava/lang/Object;", true);
        bridge.visitTypeInsn(Opcodes.CHECKCAST, "net/minecraft/world/level/material/Fluid");
        bridge.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "net/minecraft/world/level/material/Fluid", "defaultFluidState",
                "()Lnet/minecraft/world/level/material/FluidState;", false);
        bridge.visitMethodInsn(Opcodes.INVOKEINTERFACE, LegacyNeoForgeBeta34.FLUID_TINT, "color",
                "(Lnet/minecraft/world/level/material/FluidState;)I", true);
        bridge.visitInsn(Opcodes.IRETURN);
        bridge.visitMaxs(0, 0);
        bridge.visitEnd();
        return bridge;
    }

    // getCreatorModId(stack): the old override, handed the registries the game is running with.
    private static MethodNode creatorBridge(ClassNode node) {
        MethodNode bridge = new MethodNode(Opcodes.ACC_PUBLIC, "getCreatorModId", LegacyNeoForgeBeta34.NEW_CREATOR, null, null);
        bridge.visitCode();
        bridge.visitVarInsn(Opcodes.ALOAD, 0);
        bridge.visitMethodInsn(Opcodes.INVOKESTATIC, LegacyNeoForgeBeta34.HELPER, "registries", "()Lnet/minecraft/core/HolderLookup$Provider;", false);
        bridge.visitVarInsn(Opcodes.ALOAD, 1);
        bridge.visitMethodInsn(Opcodes.INVOKESPECIAL, node.name, "getCreatorModId", LegacyNeoForgeBeta34.OLD_CREATOR, false);
        bridge.visitInsn(Opcodes.ARETURN);
        bridge.visitMaxs(0, 0);
        bridge.visitEnd();
        return bridge;
    }

    private static void loadArguments(MethodNode method, String desc) {
        method.visitVarInsn(Opcodes.ALOAD, 0);
        int slot = 1;
        for (Type argument : Type.getArgumentTypes(desc)) {
            method.visitVarInsn(argument.getOpcode(Opcodes.ILOAD), slot);
            slot += argument.getSize();
        }
    }

    // Whether the jar's class, or a jar or library class above it, declares onNeighborChange itself.
    private static boolean declaredInJar(String owner, Function<String, byte[]> jarClass) {
        String current = owner;
        for (int depth = 0; current != null && depth < 32 && !isHostOwner(current); depth++) {
            byte[] bytes = jarClass.apply(current);
            if (bytes == null) return false;
            ClassNode node = new ClassNode();
            new ClassReader(bytes).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            if (declaresConcrete(node, "onNeighborChange", OLD_NEIGHBOR)) return true;
            current = node.superName;
        }
        return false;
    }

    private static boolean isHostOwner(String owner) {
        return owner.startsWith("net/minecraft/") || owner.startsWith("net/neoforged/");
    }

    private static boolean declaresAny(ClassNode node, java.util.Set<String> names, String desc) {
        return names.stream().anyMatch(name -> declaresConcrete(node, name, desc));
    }

    private static boolean declaresConcrete(ClassNode node, String name, String desc) {
        for (MethodNode method : node.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)
                    && (method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT)) == 0) {
                return true;
            }
        }
        return false;
    }

    private static boolean declares(ClassNode node, String name, String desc) {
        for (MethodNode method : node.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) return true;
        }
        return false;
    }

    private static boolean isMixin(ClassNode node) {
        for (List<AnnotationNode> annotations : java.util.Arrays.asList(node.visibleAnnotations, node.invisibleAnnotations)) {
            if (annotations == null) continue;
            for (AnnotationNode annotation : annotations) {
                if ("Lorg/spongepowered/asm/mixin/Mixin;".equals(annotation.desc)) return true;
            }
        }
        return false;
    }
}
