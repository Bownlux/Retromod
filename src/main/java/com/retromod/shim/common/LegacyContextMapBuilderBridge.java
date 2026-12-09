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

/** Sends old {@code ContextMap.Builder} calls to the 26.3 builder, which hid its constructor and renamed its methods. */
public final class LegacyContextMapBuilderBridge {

    static final String MAP = "net/minecraft/util/context/ContextMap";
    static final String BUILDER = MAP + "$Builder";
    static final String KEY = "net/minecraft/util/context/ContextKey";
    static final String KEY_SET = "net/minecraft/util/context/ContextKeySet";
    static final String HELPER = "com/retromod/generated/LegacyContextMapBuilder";
    private static final String L_BUILDER = "L" + BUILDER + ";";
    private static final String SET_DESC = "(L" + KEY + ";Ljava/lang/Object;)" + L_BUILDER;
    private static final String GET_DESC = "(L" + KEY + ";)Ljava/lang/Object;";

    private LegacyContextMapBuilderBridge() {}

    /** Registered for 26.3 and newer hosts, through each loader's 26.2 to 26.3 shim. */
    public static void register(RetromodTransformer t) {
        // The constructor became private; ContextMap.builder() hands out a new builder.
        t.registerConstructorRedirect(BUILDER, "()V", MAP, "builder", "()" + L_BUILDER);
        // Both setters became set, which also clears the key when the value is null, as withOptionalParameter did.
        t.registerMethodRedirect(BUILDER, "withParameter", SET_DESC, BUILDER, "set", SET_DESC);
        t.registerMethodRedirect(BUILDER, "withOptionalParameter", SET_DESC, BUILDER, "set", SET_DESC);
        t.registerMethodRedirect(BUILDER, "getOptionalParameter", GET_DESC, BUILDER, "get", GET_DESC);
        t.registerMethodRedirect(BUILDER, "create", "(L" + KEY_SET + ";)L" + MAP + ";",
                BUILDER, "buildAndValidate", "(L" + KEY_SET + ";)L" + MAP + ";");
        // The required read threw for a missing key, where get answers null, so it keeps its own helper.
        t.registerSyntheticClass(HELPER, generateHelper());
        t.registerMethodRedirect(BUILDER, "getParameter", GET_DESC, HELPER, "getParameter",
                "(" + L_BUILDER + "L" + KEY + ";)Ljava/lang/Object;", true);
        // The map's own optional read took the name get.
        t.registerMethodRedirect(MAP, "getOptional", GET_DESC, MAP, "get", GET_DESC);
    }

    /** {@code static Object getParameter(Builder builder, ContextKey key)}: the builder's value, or the old NoSuchElementException. */
    static byte[] generateHelper() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES) {
            @Override
            protected String getCommonSuperClass(String first, String second) {
                return "java/lang/Object";
            }
        };
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, HELPER, null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "getParameter",
                "(" + L_BUILDER + "L" + KEY + ";)Ljava/lang/Object;", null, null);
        mv.visitCode();
        Label found = new Label();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitVarInsn(ALOAD, 1);
        mv.visitMethodInsn(INVOKEVIRTUAL, BUILDER, "get", GET_DESC, false);
        mv.visitInsn(DUP);
        mv.visitJumpInsn(IFNONNULL, found);
        mv.visitTypeInsn(NEW, "java/util/NoSuchElementException");
        mv.visitInsn(DUP);
        mv.visitVarInsn(ALOAD, 1);
        mv.visitMethodInsn(INVOKESTATIC, "java/lang/String", "valueOf", "(Ljava/lang/Object;)Ljava/lang/String;", false);
        mv.visitMethodInsn(INVOKESPECIAL, "java/util/NoSuchElementException", "<init>", "(Ljava/lang/String;)V", false);
        mv.visitInsn(ATHROW);
        mv.visitLabel(found);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }
}
