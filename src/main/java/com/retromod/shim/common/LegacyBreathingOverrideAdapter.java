/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.function.BiPredicate;

/** Keeps an old mob's {@code canBreatheUnderwater()} override working on NeoForge 1.20.5 and newer, through NeoForge's drowning hook. */
public final class LegacyBreathingOverrideAdapter {

    private static final Logger LOGGER = LoggerFactory.getLogger("Retromod");

    static final String LIVING = "net/minecraft/world/entity/LivingEntity";
    static final String NAME = "canBreatheUnderwater";
    static final String RENAMED = "retromod$canBreatheUnderwater";
    // NeoForge decides drowning through this hook until 26.4, which asks canBreatheUnderFluid(Fluid) instead.
    static final String DROWN = "canDrownInFluidType";
    static final String DROWN_DESC = "(Lnet/neoforged/neoforge/fluids/FluidType;)Z";
    static final String BREATHE = "canBreatheUnderFluid";
    static final String BREATHE_DESC = "(Lnet/minecraft/world/level/material/Fluid;)Z";
    // The first NeoForge host whose hook takes the fluid and asks whether the mob breathes.
    static final String FIRST_BREATHE_HOST = "26.4";
    private static final String EXTENSION = "net/neoforged/neoforge/common/extensions/ILivingEntityExtension";

    private static volatile Boolean hostNeedsRepair;
    private static volatile String hostHook;

    private LegacyBreathingOverrideAdapter() {}

    /** Whether the host made the method final and offers one of NeoForge's drowning hooks. */
    public static boolean hostNeedsRepair() {
        Boolean known = hostNeedsRepair;
        if (known != null) return known;
        String hook = readHostHook();
        hostHook = hook;
        hostNeedsRepair = hook != null;
        return hook != null;
    }

    // DROWN through NeoForge 26.3, BREATHE from 26.4, or null where the method is not final or no hook exists.
    private static String readHostHook() {
        ClassNode living = ClassResourceInspector.read(LIVING);
        ClassNode extension = ClassResourceInspector.read(EXTENSION);
        if (living == null && extension == null) {
            String target = com.retromod.core.RetromodVersion.TARGET_MC_VERSION;
            if (!offlineNeedsRepair(com.retromod.util.McReflect.isForceNeoForge(), target)) return null;
            return offlineHook(target);
        }
        // 1.20.5 made the method final and answers it from the can_breathe_under_water tag, so an old override fails to load.
        boolean finalMethod = living != null && living.methods.stream().anyMatch(m -> m.name.equals(NAME)
                && m.desc.equals("()Z") && (m.access & Opcodes.ACC_FINAL) != 0);
        if (!finalMethod || extension == null) return null;
        if (declares(extension, DROWN, DROWN_DESC)) return DROWN;
        return declares(extension, BREATHE, BREATHE_DESC) ? BREATHE : null;
    }

    private static boolean declares(ClassNode owner, String name, String desc) {
        return owner.methods.stream().anyMatch(m -> m.name.equals(name) && m.desc.equals(desc));
    }

    /** The hook an offline NeoForge target has: the fluid one from 26.4, the fluid type one before. */
    static String offlineHook(String targetVersion) {
        return com.retromod.core.RetromodVersion.compareMcVersions(targetVersion, FIRST_BREATHE_HOST) >= 0 ? BREATHE : DROWN;
    }

    /**
     * Offline, where the host is not readable, a NeoForge target from 1.20.5 on needs the repair:
     * 1.20.5 made the method final, and NeoForge has had the drowning hook since its first release.
     */
    static boolean offlineNeedsRepair(boolean neoForgeTarget, String targetVersion) {
        return neoForgeTarget
                && com.retromod.core.RetromodVersion.compareMcVersions(targetVersion, "1.20.5") >= 0;
    }

    public static byte[] apply(byte[] classBytes) {
        if (classBytes == null || !new String(classBytes, java.nio.charset.StandardCharsets.ISO_8859_1)
                .contains(NAME) || !hostNeedsRepair()) {
            return classBytes;
        }
        String hook = hostHook;
        return apply(classBytes, RetromodTransformer::currentJarClassInheritsFrom, hook == null ? DROWN : hook);
    }

    static byte[] apply(byte[] classBytes, BiPredicate<String, String> inheritsFrom) {
        return apply(classBytes, inheritsFrom, DROWN);
    }

    static byte[] apply(byte[] classBytes, BiPredicate<String, String> inheritsFrom, String hook) {
        if (classBytes == null) return null;
        String hookDesc = BREATHE.equals(hook) ? BREATHE_DESC : DROWN_DESC;
        ClassReader reader = new ClassReader(classBytes);
        ClassNode node = new ClassNode();
        reader.accept(node, 0);
        MethodNode override = null;
        boolean hasHook = false;
        for (MethodNode method : node.methods) {
            if (method.name.equals(NAME) && method.desc.equals("()Z")
                    && (method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT)) == 0) {
                override = method;
            }
            if (method.name.equals(hook) && method.desc.equals(hookDesc)) hasHook = true;
        }
        if (override == null || (node.access & Opcodes.ACC_INTERFACE) != 0
                || node.name.startsWith("net/minecraft/") || !inheritsFrom.test(node.superName, LIVING)) {
            return classBytes;
        }
        // The final method would reject the override at load, so it moves to a private name. Callers of
        // canBreatheUnderwater() itself, such as vanilla AI, still get the tag answer.
        override.name = RENAMED;
        override.access = (override.access & ~(Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED))
                | Opcodes.ACC_PRIVATE;
        // The drowning hook answers "drowns" (false when it breathes); 26.4's answers "breathes" (true).
        int breathingAnswer = BREATHE.equals(hook) ? Opcodes.ICONST_1 : Opcodes.ICONST_0;
        // A class that already declares the host's hook keeps its own answer and only gets the rename.
        if (!hasHook) node.methods.add(hookMethod(node, hook, hookDesc, breathingAnswer));
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        LOGGER.debug("Moved {}.canBreatheUnderwater onto {}", node.name, hook);
        return writer.toByteArray();
    }

    /** The host's hook: {@code breathingAnswer} when the old override can breathe, else the parent's. */
    private static MethodNode hookMethod(ClassNode node, String name, String desc, int breathingAnswer) {
        MethodNode hook = new MethodNode(Opcodes.ACC_PUBLIC, name, desc, null, null);
        InsnList code = hook.instructions;
        LabelNode parent = new LabelNode(new Label());
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, node.name, RENAMED, "()Z", false));
        code.add(new JumpInsnNode(Opcodes.IFEQ, parent));
        code.add(new InsnNode(breathingAnswer));
        code.add(new InsnNode(Opcodes.IRETURN));
        code.add(parent);
        code.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new VarInsnNode(Opcodes.ALOAD, 1));
        code.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, node.superName, name, desc, false));
        code.add(new InsnNode(Opcodes.IRETURN));
        return hook;
    }
}
