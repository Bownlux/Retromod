/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;

import static org.objectweb.asm.Opcodes.*;

/** Keeps {@code BlockEntityType.Builder}, which 1.21.2 removed, building block entity types for Forge and NeoForge mods. */
public final class LegacyBlockEntityTypeBuilderBridge {

    static final String BUILDER = "com/retromod/generated/LegacyVanillaBlockEntityTypeBuilder";
    static final String OLD_BUILDER = "net/minecraft/world/level/block/entity/BlockEntityType$Builder";
    private static final String TYPE = "net/minecraft/world/level/block/entity/BlockEntityType";
    private static final String SUPPLIER = "L" + TYPE + "$BlockEntitySupplier;";
    private static final String BLOCKS = "[Lnet/minecraft/world/level/block/Block;";
    /** The constructor 1.21.11 and every 26.x host make public; only NeoForge adds a Block... form. */
    static final String TYPE_CONSTRUCTOR = "(" + SUPPLIER + "Ljava/util/Set;)V";

    private LegacyBlockEntityTypeBuilderBridge() {}

    /** Registers on a host without the builder. Fabric mods go through Fabric API's builder instead. */
    public static void register(RetromodTransformer t) {
        if (!hostNeedsBuilder(ClassResourceInspector.read(TYPE), ClassResourceInspector.exists(OLD_BUILDER),
                RetromodVersion.TARGET_MC_VERSION)) {
            return;
        }
        // The 1.21.2 and 26.1 shims both register it, so the second call finds it there.
        if (t.getSyntheticClasses().containsKey(BUILDER)) return;
        t.registerSyntheticClass(BUILDER, generate());
        t.registerClassRedirect(OLD_BUILDER, BUILDER);
    }

    /** A readable host without the builder whose set constructor is public; offline, from 1.21.2. */
    static boolean hostNeedsBuilder(org.objectweb.asm.tree.ClassNode type, boolean hasBuilder, String hostVersion) {
        if (type == null) return RetromodVersion.compareMcVersions(hostVersion, "1.21.2") >= 0;
        // The stand-in calls the set constructor, so a host where it is not public keeps its own path.
        boolean publicSetConstructor = type.methods.stream().anyMatch(m -> m.name.equals("<init>")
                && m.desc.equals(TYPE_CONSTRUCTOR) && (m.access & ACC_PUBLIC) != 0);
        return !hasBuilder && publicSetConstructor;
    }

    /** {@code of(supplier, blocks)} keeps both; {@code build(type)} builds the type, which needs no data fixer type now. */
    static byte[] generate() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V21, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, BUILDER, null, "java/lang/Object", null);
        cw.visitField(ACC_PRIVATE | ACC_FINAL, "factory", SUPPLIER, null, null).visitEnd();
        cw.visitField(ACC_PRIVATE | ACC_FINAL, "blocks", BLOCKS, null, null).visitEnd();

        MethodVisitor init = cw.visitMethod(ACC_PRIVATE, "<init>", "(" + SUPPLIER + BLOCKS + ")V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(ALOAD, 0);
        init.visitVarInsn(ALOAD, 1);
        init.visitFieldInsn(PUTFIELD, BUILDER, "factory", SUPPLIER);
        init.visitVarInsn(ALOAD, 0);
        init.visitVarInsn(ALOAD, 2);
        init.visitFieldInsn(PUTFIELD, BUILDER, "blocks", BLOCKS);
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        MethodVisitor of = cw.visitMethod(ACC_PUBLIC | ACC_STATIC | ACC_VARARGS, "of", "(" + SUPPLIER + BLOCKS + ")L" + BUILDER + ";", null, null);
        of.visitCode();
        of.visitTypeInsn(NEW, BUILDER);
        of.visitInsn(DUP);
        of.visitVarInsn(ALOAD, 0);
        of.visitVarInsn(ALOAD, 1);
        of.visitMethodInsn(INVOKESPECIAL, BUILDER, "<init>", "(" + SUPPLIER + BLOCKS + ")V", false);
        of.visitInsn(ARETURN);
        of.visitMaxs(0, 0);
        of.visitEnd();

        MethodVisitor build = cw.visitMethod(ACC_PUBLIC, "build", "(Lcom/mojang/datafixers/types/Type;)L" + TYPE + ";", null, null);
        build.visitCode();
        build.visitTypeInsn(NEW, TYPE);
        build.visitInsn(DUP);
        build.visitVarInsn(ALOAD, 0);
        build.visitFieldInsn(GETFIELD, BUILDER, "factory", SUPPLIER);
        // An ordered set, so a block listed twice is kept once as the old builder did.
        build.visitTypeInsn(NEW, "java/util/LinkedHashSet");
        build.visitInsn(DUP);
        build.visitVarInsn(ALOAD, 0);
        build.visitFieldInsn(GETFIELD, BUILDER, "blocks", BLOCKS);
        build.visitMethodInsn(INVOKESTATIC, "java/util/Arrays", "asList", "([Ljava/lang/Object;)Ljava/util/List;", false);
        build.visitMethodInsn(INVOKESPECIAL, "java/util/LinkedHashSet", "<init>", "(Ljava/util/Collection;)V", false);
        build.visitMethodInsn(INVOKESPECIAL, TYPE, "<init>", TYPE_CONSTRUCTOR, false);
        build.visitInsn(ARETURN);
        build.visitMaxs(0, 0);
        build.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }
}
