/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;

import static org.objectweb.asm.Opcodes.*;

/** Answers the old {@code Fluid.getBucket()}, which returned the bucket item and on 26.4 returns the item's key. */
public final class LegacyFluidBuckets264 {

    public static final String HELPER = "com/retromod/generated/LegacyFluidBuckets264";
    static final String FLUID = "net/minecraft/world/level/material/Fluid";
    private static final String ITEM = "net/minecraft/world/item/Item";
    private static final String KEY = "net/minecraft/resources/ResourceKey";
    private static final String REGISTRY = "net/minecraft/core/DefaultedRegistry";
    static final String OLD_DESC = "()L" + ITEM + ";";
    static final String HELPER_DESC = "(L" + FLUID + ";)L" + ITEM + ";";

    // The vanilla and NeoForge fluid classes a call can name; a mod's own fluid class is found through the hierarchy.
    private static final String[] SUBCLASSES = {
        "net/minecraft/world/level/material/EmptyFluid", "net/minecraft/world/level/material/FlowingFluid",
        "net/minecraft/world/level/material/WaterFluid", "net/minecraft/world/level/material/LavaFluid",
        "net/neoforged/neoforge/fluids/BaseFlowingFluid",
    };

    private LegacyFluidBuckets264() {}

    /** Registers the helper and sends every old bucket read to it; the 26.4 shim calls it. */
    public static void register(RetromodTransformer t) {
        t.registerSyntheticClass(HELPER, generateHelper());
        // A mod fluid that still declares the old getter keeps its own call.
        t.registerInheritedMethodRedirect(FLUID, "getBucket", OLD_DESC, HELPER, "getBucket", HELPER_DESC);
        for (String owner : SUBCLASSES) {
            t.registerMethodRedirect(owner, "getBucket", OLD_DESC, HELPER, "getBucket", HELPER_DESC, true);
        }
    }

    /** {@code getBucket(fluid)}: the item the fluid's bucket key names, or air, as a fluid without a bucket answered. */
    public static byte[] generateHelper() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, HELPER, null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "getBucket", HELPER_DESC, null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitMethodInsn(INVOKEVIRTUAL, FLUID, "getBucket", "()L" + KEY + ";", false);
        mv.visitVarInsn(ASTORE, 1);
        Label keyed = new Label();
        mv.visitVarInsn(ALOAD, 1);
        mv.visitJumpInsn(IFNONNULL, keyed);
        mv.visitFieldInsn(GETSTATIC, "net/minecraft/world/item/Items", "AIR", "L" + ITEM + ";");
        mv.visitInsn(ARETURN);
        // The item registry answers air for a key it does not hold, so an unregistered bucket reads as none.
        mv.visitLabel(keyed);
        mv.visitFrame(F_APPEND, 1, new Object[] {KEY}, 0, null);
        mv.visitFieldInsn(GETSTATIC, "net/minecraft/core/registries/BuiltInRegistries", "ITEM", "L" + REGISTRY + ";");
        mv.visitVarInsn(ALOAD, 1);
        mv.visitMethodInsn(INVOKEVIRTUAL, KEY, "identifier", "()Lnet/minecraft/resources/Identifier;", false);
        mv.visitMethodInsn(INVOKEINTERFACE, REGISTRY, "getValue", "(Lnet/minecraft/resources/Identifier;)Ljava/lang/Object;", true);
        mv.visitTypeInsn(CHECKCAST, ITEM);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }
}
