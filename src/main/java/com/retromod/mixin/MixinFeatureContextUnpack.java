/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.FuzzyMethodResolver;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Retypes an {@code @Inject} handler on a feature's {@code place(context)} to 26.3's {@code place(level, generator, random, origin)}. */
public final class MixinFeatureContextUnpack {

    private static final String OLD_CONTEXT = "net/minecraft/world/level/levelgen/feature/FeaturePlaceContext";
    // Retromod's stand-in for the removed context, under its own name or a mod's embedded copy of it.
    private static final String STAND_IN = "com/retromod/generated/LegacyFeaturePlaceContext";
    private static final String LEVEL = "Lnet/minecraft/world/level/WorldGenLevel;";
    private static final String GENERATOR = "Lnet/minecraft/world/level/chunk/ChunkGenerator;";
    private static final String RANDOM = "Lnet/minecraft/util/RandomSource;";
    private static final String ORIGIN = "Lnet/minecraft/core/BlockPos;";
    static final String PLACE = "(" + LEVEL + GENERATOR + RANDOM + ORIGIN + ")Z";
    /** Each context accessor and the place argument that holds its value, in argument order. */
    private static final Map<String, Integer> ACCESSORS = Map.of("level()" + LEVEL, 0, "chunkGenerator()" + GENERATOR, 1,
            "random()" + RANDOM, 2, "origin()" + ORIGIN, 3);
    private static final String CALLBACK_RETURNABLE = "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable;";

    private MixinFeatureContextUnpack() {}

    /** Returns the class with every handler it could retype, or the same bytes when none applies. */
    static byte[] apply(byte[] classBytes, FuzzyMethodResolver host, MixinLinkCheck links) {
        if (classBytes == null || host == null || !host.isIndexed()) return classBytes;
        ClassNode outline = new ClassNode();
        new ClassReader(classBytes).accept(outline, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        String target = (outline.access & Opcodes.ACC_INTERFACE) != 0 ? null : MixinHostDriftRepair.soleRemappedTarget(outline);
        if (target == null || !host.hasMethod(target, "place", PLACE)) return classBytes;
        ClassNode classNode = new ClassNode();
        new ClassReader(classBytes).accept(classNode, 0);
        int retyped = 0;
        for (MethodNode handler : classNode.methods) {
            if (retype(handler, target, host)) retyped++;
        }
        if (retyped == 0) return classBytes;
        // The retyped handler lets the whole mixin apply, so its code must link on the host or it stays inert as before.
        if (links != null && links.firstMissing(classNode, null) != null) return classBytes;
        ClassWriter writer = new com.retromod.util.SafeClassWriter(ClassWriter.COMPUTE_FRAMES);
        classNode.accept(writer);
        return writer.toByteArray();
    }

    /** Retypes one handler whose only capture is the context and which reads it only through the four accessors. */
    static boolean retype(MethodNode handler, String target, FuzzyMethodResolver host) {
        AnnotationNode inject = MixinHostDriftRepair.retypableInject(handler);
        String selector = inject == null ? null : MixinHostDriftRepair.soleSelector(inject);
        if (selector == null || !(selector.equals("place") || selector.startsWith("place("))) return false;
        Type[] args = Type.getArgumentTypes(handler.desc);
        // The context and a returnable callback, nothing else: the sugar parameters a layout keeps are not handled here.
        if (args.length != 2 || !isContext(args[0].getInternalName()) || !args[1].getDescriptor().equals(CALLBACK_RETURNABLE)) {
            return false;
        }
        // Only a sole place(level, generator, random, origin) on the host, matching the handler's instance or static form.
        List<FuzzyMethodResolver.MethodInfo> places = host.getDeclaredMethods(target).stream()
                .filter(method -> method.name().equals("place")).toList();
        if (places.size() != 1 || !places.get(0).descriptor().equals(PLACE)
                || (places.get(0).access() & Opcodes.ACC_STATIC) != (handler.access & Opcodes.ACC_STATIC)) {
            return false;
        }
        int base = (handler.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
        int context = base;
        List<VarInsnNode> loads = contextLoads(handler, context);
        if (loads == null) return false;
        // The callback and every local after the context move up three slots, past the three added arguments.
        shiftSlots(handler, context + 1, 3);
        if (handler.localVariables != null) handler.localVariables.removeIf(local -> local.index == context);
        // Each read of the context becomes a read of the argument that holds the accessor's value.
        for (VarInsnNode load : loads) {
            MethodInsnNode accessor = (MethodInsnNode) load.getNext();
            int argument = ACCESSORS.get(accessor.name + accessor.desc);
            handler.instructions.set(accessor, new VarInsnNode(Opcodes.ALOAD, base + argument));
            handler.instructions.remove(load);
        }
        handler.desc = "(" + LEVEL + GENERATOR + RANDOM + ORIGIN + CALLBACK_RETURNABLE + ")V";
        handler.signature = null;
        handler.parameters = null;
        handler.maxLocals += 3;
        put(inject, "method", new ArrayList<>(List.of("place" + PLACE)));
        return true;
    }

    private static boolean isContext(String type) {
        return type.equals(OLD_CONTEXT) || type.equals(STAND_IN) || type.endsWith("/" + STAND_IN);
    }

    /** Every load of the context slot, each followed by one of the four accessors; null when it is used any other way. */
    private static List<VarInsnNode> contextLoads(MethodNode handler, int slot) {
        List<VarInsnNode> loads = new ArrayList<>();
        for (AbstractInsnNode insn : handler.instructions) {
            if (insn instanceof IincInsnNode inc && inc.var == slot) return null;
            if (!(insn instanceof VarInsnNode var) || var.var != slot) continue;
            if (var.getOpcode() != Opcodes.ALOAD) return null;
            if (!(var.getNext() instanceof MethodInsnNode call) || call.getOpcode() != Opcodes.INVOKEVIRTUAL
                    || !isContext(call.owner) || !ACCESSORS.containsKey(call.name + call.desc)) {
                return null;
            }
            loads.add(var);
        }
        return loads;
    }

    /** Moves every local at or above {@code from} up by {@code delta}. */
    private static void shiftSlots(MethodNode handler, int from, int delta) {
        for (AbstractInsnNode insn : handler.instructions) {
            if (insn instanceof VarInsnNode var && var.var >= from) var.var += delta;
            if (insn instanceof IincInsnNode inc && inc.var >= from) inc.var += delta;
        }
        if (handler.localVariables != null) {
            for (LocalVariableNode local : handler.localVariables) {
                if (local.index >= from) local.index += delta;
            }
        }
    }

    private static void put(AnnotationNode annotation, String key, Object newValue) {
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i))) {
                annotation.values.set(i + 1, newValue);
                return;
            }
        }
        annotation.values.add(key);
        annotation.values.add(newValue);
    }
}
