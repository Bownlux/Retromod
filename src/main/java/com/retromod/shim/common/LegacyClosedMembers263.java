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
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.function.Function;

/** Routes old uses of the entity and structure members 26.3 made private, static or retyped to forms the host allows. */
public final class LegacyClosedMembers263 {

    static final String HELPER = "com/retromod/generated/LegacyClosedMembers263";
    static final String PRIVATE_CALLS = RebuiltApiClasses.ROOT + "minecraft/LegacyPrivateCalls263";

    static final String ENTITY = "net/minecraft/world/entity/Entity";
    static final String VIEW_VECTOR = "(FF)Lnet/minecraft/world/phys/Vec3;";
    static final String MINESHAFT = "net/minecraft/world/level/levelgen/structure/structures/MineshaftPieces";
    /** The piece generator's 26.2 shape, which old wideners and access transformers name. */
    static final String OLD_PIECE = "(Lnet/minecraft/world/level/levelgen/structure/StructurePiece;"
            + "Lnet/minecraft/world/level/levelgen/structure/StructurePieceAccessor;Lnet/minecraft/util/RandomSource;III"
            + "Lnet/minecraft/core/Direction;I)L" + MINESHAFT + "$MineShaftPiece;";
    /** The release that made these changes. */
    static final String VERSION = "26.3";

    /** What the host changed: the invulnerable time field went private, the view vector static, the piece generator retyped. */
    record Changes(boolean invulnerableTime, boolean viewVector, boolean piece) {}

    private LegacyClosedMembers263() {}

    public static void register(RetromodTransformer t) {
        register(t, ClassResourceInspector::read);
    }

    static void register(RetromodTransformer t, Function<String, ClassNode> host) {
        Changes changes = changes(host);
        // Entity.invulnerableTime is private now, behind a getter and setter that read and write it as the field did.
        if (changes.invulnerableTime()) {
            t.registerInheritedFieldAccessorRedirect(ENTITY, "invulnerableTime", "I",
                    "getInvulnerableTime", "()I", "setInvulnerableTime", "(I)V");
        }
        // calculateViewVector became static, so an instance call needs a helper that drops the receiver; a static call stays.
        if (changes.viewVector()) {
            t.registerSyntheticClass(HELPER, generateHelper());
            t.registerInheritedMethodRedirect(ENTITY, "calculateViewVector", VIEW_VECTOR,
                    HELPER, "calculateViewVector", "(L" + ENTITY + ";" + VIEW_VECTOR.substring(1));
        }
        // The private piece generator now takes the builder, so a widener that opened its 26.2 shape opens nothing.
        if (changes.piece()) {
            RebuiltApiClasses.registerTree(t, PRIVATE_CALLS);
            t.registerMethodRedirect(MINESHAFT, "generateAndAddPiece", OLD_PIECE, PRIVATE_CALLS, "generateAndAddPiece",
                    "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;IIILjava/lang/Object;I)Ljava/lang/Object;");
        }
    }

    /** The changes this host made; offline, where host classes may be unreadable, a host from 26.3 has them all. */
    static Changes changes(Function<String, ClassNode> host) {
        boolean from263 = RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, VERSION) >= 0;
        ClassNode entity = host.apply(ENTITY);
        ClassNode pieces = host.apply(MINESHAFT);
        boolean invulnerableTime = entity == null ? from263 : isPrivateField(entity, "invulnerableTime", "I")
                && hasMethod(entity, "getInvulnerableTime", "()I") && hasMethod(entity, "setInvulnerableTime", "(I)V");
        boolean viewVector = entity == null ? from263 : isStaticMethod(entity, "calculateViewVector", VIEW_VECTOR);
        boolean piece = pieces == null ? from263 : !hasMethod(pieces, "generateAndAddPiece", OLD_PIECE);
        return new Changes(invulnerableTime, viewVector, piece);
    }

    /** {@code calculateViewVector(entity, xRot, yRot)}: 26.3's static view vector, which never read the entity. */
    static byte[] generateHelper() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER, HELPER, null, "java/lang/Object", null);
        MethodVisitor view = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "calculateViewVector",
                "(L" + ENTITY + ";" + VIEW_VECTOR.substring(1), null, null);
        view.visitCode();
        view.visitVarInsn(Opcodes.FLOAD, 1);
        view.visitVarInsn(Opcodes.FLOAD, 2);
        view.visitMethodInsn(Opcodes.INVOKESTATIC, ENTITY, "calculateViewVector", VIEW_VECTOR, false);
        view.visitInsn(Opcodes.ARETURN);
        view.visitMaxs(0, 0);
        view.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static boolean isPrivateField(ClassNode owner, String name, String desc) {
        for (FieldNode field : owner.fields) {
            if (field.name.equals(name) && field.desc.equals(desc)) return (field.access & Opcodes.ACC_PRIVATE) != 0;
        }
        return false;
    }

    private static boolean isStaticMethod(ClassNode owner, String name, String desc) {
        for (MethodNode method : owner.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) return (method.access & Opcodes.ACC_STATIC) != 0;
        }
        return false;
    }

    private static boolean hasMethod(ClassNode owner, String name, String desc) {
        for (MethodNode method : owner.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) return true;
        }
        return false;
    }
}
