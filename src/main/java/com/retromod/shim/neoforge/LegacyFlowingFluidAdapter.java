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
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.nio.charset.StandardCharsets;
import java.util.function.BiPredicate;

/** Keeps a 26.3 subclass of NeoForge's flowing fluid from undoing 26.4's fluid, which holds the source and flowing forms. */
public final class LegacyFlowingFluidAdapter {

    /** Turned on by {@link LegacyNeoForgeFluids264} on hosts that take the fluid rebuild. */
    public static final String FLAG = "legacy-flowing-fluid-264";
    static final String OLD_NEO = "net/neoforged/neoforge/fluids/BaseFlowingFluid";
    static final String OLD_FORGE = "net/minecraftforge/fluids/ForgeFlowingFluid";
    static final String STAND_IN = RebuiltApiClasses.ROOT + "neoforge/fluids/LegacyFlowingFluid";
    static final String STATE = "(Lnet/minecraft/world/level/material/FluidState;)";
    static final String BUILDER = "net/minecraft/world/level/block/state/StateDefinition$Builder";
    static final String STATE_DEFINITION = "(L" + BUILDER + ";)V";
    static final String ADD = "([Lnet/minecraft/world/level/block/state/properties/Property;)L" + BUILDER + ";";
    static final String RENAMED_PREFIX = "retromod$legacy264$";

    private LegacyFlowingFluidAdapter() {}

    /** Applies to a transformed class when the fluid rebuild is on. */
    public static byte[] apply(byte[] classBytes) {
        if (classBytes == null || !new String(classBytes, StandardCharsets.ISO_8859_1).contains("FluidState")) return classBytes;
        return apply(classBytes, RetromodTransformer::currentJarClassInheritsFrom);
    }

    static byte[] apply(byte[] classBytes, BiPredicate<String, String> inheritsFrom) {
        ClassNode node = new ClassNode();
        new ClassReader(classBytes).accept(node, 0);
        if ((node.access & Opcodes.ACC_INTERFACE) != 0 || node.name.startsWith(RebuiltApiClasses.ROOT)
                || !extendsOldFlowingFluid(node.superName, inheritsFrom)) {
            return classBytes;
        }
        boolean changed = false;
        for (MethodNode method : node.methods) {
            if ((method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT)) != 0) continue;
            // 26.3's source form answered true and 8, its flowing form false and the level. 26.4's fluid answers from the
            // state's own source and level properties, so the old answers are kept only under a private name.
            if ((method.name.equals("isSource") && method.desc.equals(STATE + "Z"))
                    || (method.name.equals("getAmount") && method.desc.equals(STATE + "I"))) {
                method.name = RENAMED_PREFIX + method.name;
                method.access = (method.access & ~(Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED)) | Opcodes.ACC_PRIVATE;
                changed = true;
            }
            // 26.3's flowing form added the level property, which 26.4's fluid already has.
            if (method.name.equals("createFluidStateDefinition") && method.desc.equals(STATE_DEFINITION)) {
                changed |= tolerateDuplicateProperties(method);
            }
        }
        if (!changed) return classBytes;
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    // Direct subclasses already name the stand-in; a deeper one is found through the mod's original class files.
    private static boolean extendsOldFlowingFluid(String superName, BiPredicate<String, String> inheritsFrom) {
        if (superName == null) return false;
        if (superName.equals(STAND_IN) || superName.startsWith(STAND_IN + "$")) return true;
        return inheritsFrom.test(superName, OLD_NEO) || inheritsFrom.test(superName, OLD_FORGE);
    }

    private static boolean tolerateDuplicateProperties(MethodNode method) {
        boolean changed = false;
        for (AbstractInsnNode insn : method.instructions.toArray()) {
            if (insn instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKEVIRTUAL && call.owner.equals(BUILDER)
                    && call.name.equals("add") && call.desc.equals(ADD)) {
                method.instructions.set(call, new MethodInsnNode(Opcodes.INVOKESTATIC, STAND_IN, "addMissing",
                        "(L" + BUILDER + ";[Lnet/minecraft/world/level/block/state/properties/Property;)L" + BUILDER + ";", false));
                changed = true;
            }
        }
        return changed;
    }
}
