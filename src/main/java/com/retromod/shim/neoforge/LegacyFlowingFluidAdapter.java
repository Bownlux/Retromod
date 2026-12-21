/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import com.retromod.core.RetromodTransformer;
import com.retromod.shim.common.OldRenderShapes;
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

/** Keeps a 26.3 fluid class from undoing 26.4's fluid, which holds the source and flowing forms, on every loader. */
public final class LegacyFlowingFluidAdapter {

    /** Turned on through {@link #register} by the 26.4 shims: the vanilla one for every loader, and NeoForge's fluid rebuild. */
    public static final String FLAG = "legacy-flowing-fluid-264";
    static final String OLD_NEO = "net/neoforged/neoforge/fluids/BaseFlowingFluid";
    static final String OLD_FORGE = "net/minecraftforge/fluids/ForgeFlowingFluid";
    static final String STAND_IN = RebuiltApiClasses.ROOT + "neoforge/fluids/LegacyFlowingFluid";
    static final String FORGE_STAND_IN = RebuiltApiClasses.ROOT + "forge/fluids/LegacyForgeFlowingFluid264";
    static final String FLOWING_FLUID = "net/minecraft/world/level/material/FlowingFluid";
    static final String FLUID = "net/minecraft/world/level/material/Fluid";
    static final String MATERIAL = RebuiltApiClasses.ROOT + "minecraft/world/level/material/";
    static final String FLOWING_BASE = MATERIAL + "LegacyFlowingFluidBase264";
    static final String FLUID_BASE = MATERIAL + "LegacyFluidBase264";
    static final String SETTINGS = MATERIAL + "LegacyFluidSettings264";
    static final String STATE = "(Lnet/minecraft/world/level/material/FluidState;)";
    static final String BUILDER = "net/minecraft/world/level/block/state/StateDefinition$Builder";
    static final String STATE_DEFINITION = "(L" + BUILDER + ";)V";
    static final String ADD = "([Lnet/minecraft/world/level/block/state/properties/Property;)L" + BUILDER + ";";
    static final String OLD_BUCKET = "()Lnet/minecraft/world/item/Item;";
    static final String NEW_BUCKET = "()Lnet/minecraft/resources/ResourceKey;";
    static final String RENAMED_PREFIX = "retromod$legacy264$";

    // Where a class sits: under NeoForge's or Forge's rebuilt flowing fluid, under a vanilla flowing fluid, or under a plain fluid.
    enum Kind { NEOFORGE, VANILLA_FLOWING, VANILLA_PLAIN }

    private LegacyFlowingFluidAdapter() {}

    /** Turns the adapter on and adds the rebuilt helper its rewritten calls name. */
    public static void register(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, SETTINGS);
        t.enablePostProcess(FLAG);
    }

    /** Applies to a transformed class when the fluid rebuild is on. */
    public static byte[] apply(byte[] classBytes) {
        if (classBytes == null || !new String(classBytes, StandardCharsets.ISO_8859_1).contains("FluidState")) return classBytes;
        return apply(classBytes, RetromodTransformer::currentJarClassInheritsFrom);
    }

    static byte[] apply(byte[] classBytes, BiPredicate<String, String> inheritsFrom) {
        ClassNode node = new ClassNode();
        new ClassReader(classBytes).accept(node, 0);
        // A mixin's members land on its target, which this adapter repairs itself.
        if ((node.access & Opcodes.ACC_INTERFACE) != 0 || node.name.startsWith(RebuiltApiClasses.ROOT)
                || OldRenderShapes.isMixin(node)) {
            return classBytes;
        }
        Kind kind = kindOf(node.superName, inheritsFrom);
        if (kind == null) return classBytes;
        boolean changed = false;
        for (MethodNode method : node.methods) {
            if ((method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT)) != 0 || kind == Kind.VANILLA_PLAIN) continue;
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
        // NeoForge's rebuilt fluid answers an old bucket getter itself; a vanilla one gets the 26.4 form here.
        if (kind != Kind.NEOFORGE) changed |= addBucketBridge(node);
        if (!changed) return classBytes;
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    // Direct subclasses name a rebuilt base already; a deeper one is found through the mod's original class files.
    static Kind kindOf(String superName, BiPredicate<String, String> inheritsFrom) {
        if (superName == null) return null;
        if (superName.equals(STAND_IN) || superName.startsWith(STAND_IN + "$")) return Kind.NEOFORGE;
        if (superName.equals(FORGE_STAND_IN) || superName.startsWith(FORGE_STAND_IN + "$")) return Kind.NEOFORGE;
        if (superName.equals(FLOWING_BASE)) return Kind.VANILLA_FLOWING;
        if (superName.equals(FLUID_BASE)) return Kind.VANILLA_PLAIN;
        // NeoForge's old base is a vanilla flowing fluid too, so it is asked about first.
        if (inheritsFrom.test(superName, OLD_NEO) || inheritsFrom.test(superName, OLD_FORGE)) return Kind.NEOFORGE;
        if (inheritsFrom.test(superName, FLOWING_FLUID)) return Kind.VANILLA_FLOWING;
        if (inheritsFrom.test(superName, FLUID)) return Kind.VANILLA_PLAIN;
        return null;
    }

    private static boolean tolerateDuplicateProperties(MethodNode method) {
        boolean changed = false;
        for (AbstractInsnNode insn : method.instructions.toArray()) {
            if (insn instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKEVIRTUAL && call.owner.equals(BUILDER)
                    && call.name.equals("add") && call.desc.equals(ADD)) {
                method.instructions.set(call, new MethodInsnNode(Opcodes.INVOKESTATIC, SETTINGS, "addMissing",
                        "(L" + BUILDER + ";[Lnet/minecraft/world/level/block/state/properties/Property;)L" + BUILDER + ";", false));
                changed = true;
            }
        }
        return changed;
    }

    // 26.4's getBucket() returns the item's id; a class that still answers the item gets that form, which asks its old one.
    private static boolean addBucketBridge(ClassNode node) {
        MethodNode old = declared(node, "getBucket", OLD_BUCKET);
        if (old == null || (old.access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT)) != 0
                || declared(node, "getBucket", NEW_BUCKET) != null) {
            return false;
        }
        MethodNode bridge = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_SYNTHETIC, "getBucket", NEW_BUCKET, null, null);
        bridge.visitCode();
        bridge.visitVarInsn(Opcodes.ALOAD, 0);
        // Virtual, so a subclass that overrides only the old getter is still asked.
        bridge.visitMethodInsn(Opcodes.INVOKEVIRTUAL, node.name, "getBucket", OLD_BUCKET, false);
        bridge.visitMethodInsn(Opcodes.INVOKESTATIC, SETTINGS, "bucketKey",
                "(Lnet/minecraft/world/item/Item;)Lnet/minecraft/resources/ResourceKey;", false);
        bridge.visitInsn(Opcodes.ARETURN);
        bridge.visitMaxs(0, 0);
        bridge.visitEnd();
        node.methods.add(bridge);
        return true;
    }

    private static MethodNode declared(ClassNode node, String name, String desc) {
        return node.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(desc)).findFirst().orElse(null);
    }
}
