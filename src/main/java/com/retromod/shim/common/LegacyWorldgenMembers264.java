/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;

import static org.objectweb.asm.Opcodes.*;

/** 26.4's reshaped worldgen and fluid members: noise columns, structure templates, tree growers and the falling property. */
public final class LegacyWorldgenMembers264 {

    static final String HELPER = "com/retromod/generated/LegacyWorldgenMembers264";
    static final String WORLDGEN = RebuiltApiClasses.ROOT + "minecraft/world/level/levelgen/LegacyWorldgen264";
    static final String FALLING = RebuiltApiClasses.ROOT + "minecraft/world/level/material/LegacyFallingFluids264";
    private static final String STATES = "[Lnet/minecraft/world/level/block/state/BlockState;";
    private static final String COLUMN = "net/minecraft/world/level/levelgen/NoiseColumn";
    private static final String TEMPLATE = "net/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplate";
    private static final String MANAGER = "net/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplateManager";
    private static final String GROWER = "net/minecraft/world/level/block/grower/TreeGrower";
    // TreeGrower's constructor after the name 26.4 dropped.
    private static final String GROWER_ARGS = "Lnet/minecraft/util/random/WeightedList;Lnet/minecraft/util/random/WeightedList;"
            + "Lnet/minecraft/util/random/WeightedList;Lnet/minecraft/resources/ResourceKey;";

    // The classes an old read of FALLING can name, read from the 26.3 jar.
    static final String[] FALLING_OWNERS = {
        "net/minecraft/world/level/block/state/properties/BlockStateProperties", "net/minecraft/world/level/material/FlowingFluid",
        "net/minecraft/world/level/material/WaterFluid", "net/minecraft/world/level/material/LavaFluid",
    };

    private LegacyWorldgenMembers264() {}

    /** Registers the repairs; the 26.4 shim calls this, so 26.3 and older hosts keep their members. */
    public static void register(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, WORLDGEN);
        // A column of states becomes 26.4's column of air, solid and fluid; 26.3 kept the class under world/level.
        for (String owner : new String[] {COLUMN, "net/minecraft/world/level/NoiseColumn"}) {
            t.registerConstructorRedirect(owner, "(I" + STATES + ")V", WORLDGEN, "noiseColumn", "(I" + STATES + ")L" + COLUMN + ";");
        }
        // 26.4 loads a template only into a new one; an old caller fills the template it made.
        String load = "(Lnet/minecraft/core/HolderGetter;Lnet/minecraft/nbt/CompoundTag;)V";
        t.registerMethodRedirect(TEMPLATE, "load", load, WORLDGEN, "load", "(L" + TEMPLATE + ";" + load.substring(1), true);
        // The constructor went private on 26.4 (NeoForge widens it again), so the template the mod makes comes from the helper.
        t.registerConstructorRedirect(TEMPLATE, "()V", WORLDGEN, "newTemplate", "()L" + TEMPLATE + ";");
        // fillFromWorld went private too, behind createFromWorld, which makes a new template; an old caller fills its own.
        String fill = "(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Vec3i;ZLjava/util/List;)V";
        t.registerMethodRedirect(TEMPLATE, "fillFromWorld", fill, WORLDGEN, "fillFromWorld", "(L" + TEMPLATE + ";" + fill.substring(1), true);
        // getOrCreate stores a new template for a missing id; 26.4's getOrEmpty would hand out the shared empty one.
        String byId = "(Lnet/minecraft/resources/Identifier;)L" + TEMPLATE + ";";
        t.registerMethodRedirect(MANAGER, "getOrCreate", byId, WORLDGEN, "getOrCreate", "(L" + MANAGER + ";" + byId.substring(1), true);
        // A tree grower lost its name, which only its removed codec read.
        t.registerSyntheticClass(HELPER, generateHelper());
        t.registerConstructorRedirect(GROWER, "(Ljava/lang/String;" + GROWER_ARGS + ")V", HELPER, "treeGrower",
                "(Ljava/lang/String;" + GROWER_ARGS + ")L" + GROWER + ";");
        // FALLING is gone; a fluid state says whether it falls. LegacyOverrides264Adapter turns a read of its value into that.
        RebuiltApiClasses.registerTree(t, FALLING);
        for (String owner : FALLING_OWNERS) {
            t.registerStandInStaticFieldBridge(owner, "FALLING", FALLING, "falling",
                    "()Lnet/minecraft/world/level/block/state/properties/BooleanProperty;");
        }
    }

    /** {@code treeGrower(name, ...)}: 26.4's tree grower from the same lists and key. */
    public static byte[] generateHelper() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, HELPER, null, "java/lang/Object", null);
        MethodVisitor tree = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "treeGrower", "(Ljava/lang/String;" + GROWER_ARGS + ")L" + GROWER + ";",
                null, null);
        tree.visitCode();
        tree.visitTypeInsn(NEW, GROWER);
        tree.visitInsn(DUP);
        for (int slot = 1; slot <= 4; slot++) tree.visitVarInsn(ALOAD, slot);
        tree.visitMethodInsn(INVOKESPECIAL, GROWER, "<init>", "(" + GROWER_ARGS + ")V", false);
        tree.visitInsn(ARETURN);
        tree.visitMaxs(0, 0);
        tree.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }
}
