/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.fabric;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.objectweb.asm.Opcodes.*;

/** Links entity members 1.20.5 moved or turned into record accessors, for intermediary-named Fabric mods on hosts before 26.1. */
public final class Pre1_20_5EntityMembersBridge {

    private static final Logger LOGGER = LoggerFactory.getLogger("Retromod");

    static final String HELPER = "com/retromod/generated/LegacyEntityHandSlots";
    static final String ENTITY = "net/minecraft/class_1297";
    static final String LIVING = "net/minecraft/class_1309";
    static final String DIMENSIONS = "net/minecraft/class_4048";
    static final String RANDOM_DESC = "()Lnet/minecraft/class_5819;";
    static final String SLOTS_DESC = "()Ljava/lang/Iterable;";
    static final String STACK_DESC = "()Lnet/minecraft/class_1799;";
    static final String HELPER_SLOTS_DESC = "(L" + ENTITY + ";)Ljava/lang/Iterable;";

    /** EntityDimensions' old fields and the record accessors that hold them now: width, height, fixed. */
    private static final String[][] DIMENSION_FIELDS = {
            {"field_18067", "comp_2185", "()F"}, {"field_18068", "comp_2186", "()F"}, {"field_18069", "comp_2189", "()Z"}};

    private Pre1_20_5EntityMembersBridge() {}

    /** Registers each member the host moved, read from the host's own classes. */
    public static void register(RetromodTransformer transformer) {
        ClassNode entity = ClassResourceInspector.read(ENTITY);
        ClassNode living = ClassResourceInspector.read(LIVING);
        ClassNode dimensions = ClassResourceInspector.read(DIMENSIONS);
        if (entity == null || living == null || dimensions == null) return;
        // EntityDimensions became a record, whose fields are private, so reads go through its accessors.
        if (!hasField(dimensions, "field_18067") && declares(dimensions, "comp_2185", "()F")) {
            registerDimensions(transformer);
        }
        // getRandom moved up from LivingEntity to Entity.
        if (!declares(living, "method_6051", RANDOM_DESC) && declares(entity, "method_59922", RANDOM_DESC)) {
            registerRandom(transformer);
        }
        // The hand items moved down to LivingEntity, where every other entity held none, and 1.21.11 dropped them there.
        if (!declares(entity, "method_5877", SLOTS_DESC)) {
            registerHandSlots(transformer);
        }
        LOGGER.debug("Checked the pre-1.20.5 entity member links against the host");
    }

    /** Unconditional registration for offline transforms and transform-shape tests. */
    public static void registerRedirects(RetromodTransformer transformer) {
        registerDimensions(transformer);
        registerRandom(transformer);
        registerHandSlots(transformer);
    }

    static void registerDimensions(RetromodTransformer transformer) {
        for (String[] field : DIMENSION_FIELDS) {
            // Read only: the record cannot be written, and no old mod wrote these final fields.
            transformer.registerFieldAccessorRedirect(DIMENSIONS, field[0], field[1], field[2], null, null);
        }
    }

    static void registerRandom(RetromodTransformer transformer) {
        transformer.registerMethodRedirect(LIVING, "method_6051", RANDOM_DESC, ENTITY, "method_59922", RANDOM_DESC);
    }

    static void registerHandSlots(RetromodTransformer transformer) {
        transformer.registerSyntheticClass(HELPER, generateHelper());
        transformer.registerMethodRedirect(ENTITY, "method_5877", SLOTS_DESC, HELPER, "method_5877", HELPER_SLOTS_DESC, true);
    }

    private static boolean declares(ClassNode owner, String name, String desc) {
        for (MethodNode method : owner.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) return true;
        }
        return false;
    }

    private static boolean hasField(ClassNode owner, String name) {
        for (FieldNode field : owner.fields) {
            if (field.name.equals(name)) return true;
        }
        return false;
    }

    /** {@code static Iterable method_5877(Entity e)}: a living entity's main and off hand items, an empty list for any other. */
    static byte[] generateHelper() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES) {
            @Override
            protected String getCommonSuperClass(String first, String second) {
                return "java/lang/Object";
            }
        };
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, HELPER, null, "java/lang/Object", null);
        MethodVisitor slots = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "method_5877", HELPER_SLOTS_DESC, null, null);
        slots.visitCode();
        Label notLiving = new Label();
        slots.visitVarInsn(ALOAD, 0);
        slots.visitTypeInsn(INSTANCEOF, LIVING);
        slots.visitJumpInsn(IFEQ, notLiving);
        // getMainHandStack() and getOffHandStack(), which every host from 1.20.5 to 1.21.11 keeps.
        slots.visitVarInsn(ALOAD, 0);
        slots.visitTypeInsn(CHECKCAST, LIVING);
        slots.visitMethodInsn(INVOKEVIRTUAL, LIVING, "method_6047", STACK_DESC, false);
        slots.visitVarInsn(ALOAD, 0);
        slots.visitTypeInsn(CHECKCAST, LIVING);
        slots.visitMethodInsn(INVOKEVIRTUAL, LIVING, "method_6079", STACK_DESC, false);
        slots.visitMethodInsn(INVOKESTATIC, "java/util/List", "of", "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/util/List;", true);
        slots.visitInsn(ARETURN);
        slots.visitLabel(notLiving);
        slots.visitMethodInsn(INVOKESTATIC, "java/util/List", "of", "()Ljava/util/List;", true);
        slots.visitInsn(ARETURN);
        slots.visitMaxs(0, 0);
        slots.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }
}
