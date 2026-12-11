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
import java.util.List;
import java.util.function.BiPredicate;

/** Gives an old entity's fluid type override the NeoForge 26.4 hook that asks the same question per fluid. */
public final class LegacyFluidHookAdapter {

    /** Turned on by {@link LegacyNeoForgeFluids264} on hosts whose entities have the per-fluid hooks. */
    public static final String FLAG = "legacy-fluid-hooks-264";
    static final String ENTITY = "net/minecraft/world/entity/Entity";
    static final String L_TYPE = "L" + LegacyNeoForgeFluids264.TYPE + ";";
    static final String L_FLUID = "Lnet/minecraft/world/level/material/Fluid;";
    static final String L_HOLDER = "Lnet/minecraft/core/Holder;";
    static final String L_ENTITY = "L" + ENTITY + ";";

    /** An old override, as the class redirect left it, and the 26.4 hook that replaces it. */
    record Hook(String oldName, String oldDesc, String newName, String newDesc, String superHelper, boolean byHolder, boolean inverted) {}

    // The dismount hook takes the fluid as a holder and asks the opposite of canBeRiddenUnderFluidType.
    static final List<Hook> HOOKS = List.of(
            new Hook("isPushedByFluid", "(" + L_TYPE + ")Z", "isPushedByFluid", "(" + L_FLUID + ")Z",
                    "superIsPushedByFluid", false, false),
            new Hook("getFluidMotionScale", "(" + L_TYPE + ")D", "getFluidMotionScale", "(" + L_FLUID + ")D",
                    "superGetFluidMotionScale", false, false),
            new Hook("canBeRiddenUnderFluidType", "(" + L_TYPE + L_ENTITY + ")Z", "dismountsUnderFluid",
                    "(" + L_HOLDER + L_ENTITY + ")Z", "superCanBeRiddenUnderFluidType", true, true));

    private LegacyFluidHookAdapter() {}

    /** Applies to a transformed class when the fluid hook repair is on. */
    public static byte[] apply(byte[] classBytes) {
        if (classBytes == null || !new String(classBytes, StandardCharsets.ISO_8859_1).contains("LegacyFluidType")) return classBytes;
        return apply(classBytes, RetromodTransformer::currentJarClassInheritsFrom);
    }

    static byte[] apply(byte[] classBytes, BiPredicate<String, String> inheritsFrom) {
        ClassNode node = new ClassNode();
        new ClassReader(classBytes).accept(node, 0);
        if ((node.access & Opcodes.ACC_INTERFACE) != 0 || node.name.startsWith(RebuiltApiClasses.ROOT) || node.superName == null) {
            return classBytes;
        }
        List<Hook> overridden = HOOKS.stream().filter(hook -> overrides(node, hook)).toList();
        if (overridden.isEmpty() || !inheritsFrom.test(node.superName, ENTITY)) return classBytes;
        for (Hook hook : overridden) {
            // A class written for both shapes already answers 26.4 itself.
            if (find(node, hook.newName(), hook.newDesc()) == null) node.methods.add(bridge(node.name, hook));
            // The old override's super call must reach the parent's 26.4 hook, or the bridge would run the override again.
            for (MethodNode method : node.methods) superCalls(method, node.superName, hook);
        }
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    private static boolean overrides(ClassNode node, Hook hook) {
        MethodNode old = find(node, hook.oldName(), hook.oldDesc());
        return old != null && (old.access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT)) == 0;
    }

    private static MethodNode find(ClassNode node, String name, String desc) {
        for (MethodNode method : node.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) return method;
        }
        return null;
    }

    // The 26.4 hook reads the old type of its fluid and asks the old override.
    private static MethodNode bridge(String owner, Hook hook) {
        MethodNode bridge = new MethodNode(Opcodes.ACC_PUBLIC, hook.newName(), hook.newDesc(), null, null);
        InsnList code = bridge.instructions;
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new VarInsnNode(Opcodes.ALOAD, 1));
        code.add(types(hook.byHolder() ? "forHolder" : "forFluid", "(" + (hook.byHolder() ? L_HOLDER : L_FLUID) + ")" + L_TYPE));
        // The rest of the arguments pass through as they are.
        Type[] arguments = Type.getArgumentTypes(hook.newDesc());
        int slot = 2;
        for (int i = 1; i < arguments.length; i++) {
            code.add(new VarInsnNode(arguments[i].getOpcode(Opcodes.ILOAD), slot));
            slot += arguments[i].getSize();
        }
        code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, owner, hook.oldName(), hook.oldDesc(), false));
        if (hook.inverted()) {
            code.add(new InsnNode(Opcodes.ICONST_1));
            code.add(new InsnNode(Opcodes.IXOR));
        }
        code.add(new InsnNode(Type.getReturnType(hook.newDesc()).getOpcode(Opcodes.IRETURN)));
        return bridge;
    }

    // The redirect sent the old super call to the helper's super form; it becomes a super call of the parent's 26.4 hook.
    private static void superCalls(MethodNode method, String superName, Hook hook) {
        String helperDesc = "(" + L_ENTITY + hook.oldDesc().substring(1);
        for (AbstractInsnNode insn : method.instructions.toArray()) {
            if (!(insn instanceof MethodInsnNode call) || call.getOpcode() != Opcodes.INVOKESTATIC
                    || !call.owner.equals(LegacyNeoForgeFluids264.TYPES) || !call.name.equals(hook.superHelper())
                    || !call.desc.equals(helperDesc)) {
                continue;
            }
            InsnList replacement = new InsnList();
            // The receiver is this and the type is second on the stack; any later argument is a single reference.
            boolean laterArgument = Type.getArgumentTypes(hook.oldDesc()).length > 1;
            if (laterArgument) replacement.add(new InsnNode(Opcodes.SWAP));
            replacement.add(types(hook.byHolder() ? "holderOf" : "fluidOf", "(" + L_TYPE + ")" + (hook.byHolder() ? L_HOLDER : L_FLUID)));
            if (laterArgument) replacement.add(new InsnNode(Opcodes.SWAP));
            replacement.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, superName, hook.newName(), hook.newDesc(), false));
            if (hook.inverted()) {
                replacement.add(new InsnNode(Opcodes.ICONST_1));
                replacement.add(new InsnNode(Opcodes.IXOR));
            }
            method.instructions.insert(call, replacement);
            method.instructions.remove(call);
        }
    }

    private static MethodInsnNode types(String name, String desc) {
        return new MethodInsnNode(Opcodes.INVOKESTATIC, LegacyNeoForgeFluids264.TYPES, name, desc, false);
    }
}
