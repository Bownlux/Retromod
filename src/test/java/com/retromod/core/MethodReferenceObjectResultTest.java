/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;

import java.util.Map;
import java.util.function.BiFunction;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** A static method reference follows a redirect to a helper that takes and returns Object, and still links and runs. */
class MethodReferenceObjectResultTest {

    private static final String OLD = "test/objectresult/OldFactory";
    private static final String HELPER = "test/objectresult/ObjectHelper";
    private static final String CALLER = "test/objectresult/Caller";
    private static final String MAKER = "test/objectresult/Maker";
    private static final String OLD_DESC = "(Ljava/lang/String;Ljava/lang/Integer;)Ljava/lang/CharSequence;";
    private static final String HELPER_DESC = "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;";
    private static final Handle METAFACTORY = new Handle(H_INVOKESTATIC,
            "java/lang/invoke/LambdaMetafactory", "metafactory",
            "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                    + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)"
                    + "Ljava/lang/invoke/CallSite;", false);

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();

    @AfterEach
    void cleanUp() {
        transformer.clearRedirectsForTesting();
    }

    @Test
    @SuppressWarnings("unchecked")
    void bifunctionReferenceRunsTheObjectHelper() throws Exception {
        transformer.registerMethodRedirect(OLD, "make", OLD_DESC, HELPER, "make", HELPER_DESC);
        byte[] caller = transformer.transformClass(caller("java/util/function/BiFunction", "apply", HELPER_DESC,
                new Handle(H_INVOKESTATIC, OLD, "make", OLD_DESC, false)), CALLER + ".class");

        assertEquals(new Handle(H_INVOKESTATIC, HELPER, "make", HELPER_DESC, false), implementation(caller));
        BiFunction<String, Integer, CharSequence> function = (BiFunction<String, Integer, CharSequence>)
                load(caller).loadClass(CALLER.replace('/', '.')).getMethod("bind").invoke(null);
        assertEquals("id", function.apply("id", 3), "the helper's result reaches the caller");
    }

    @Test
    void typedInterfaceGetsTheResultCastBack() throws Exception {
        transformer.registerMethodRedirect(OLD, "make", OLD_DESC, HELPER, "make", HELPER_DESC);
        byte[] caller = transformer.transformClass(caller(MAKER, "make", OLD_DESC,
                new Handle(H_INVOKESTATIC, OLD, "make", OLD_DESC, false)), CALLER + ".class");

        ClassLoader loader = load(caller);
        Object maker = loader.loadClass(CALLER.replace('/', '.')).getMethod("bind").invoke(null);
        Object result = loader.loadClass(MAKER.replace('/', '.')).getMethod("make", String.class, Integer.class)
                .invoke(maker, "id", 3);
        assertEquals("id", result, "the metafactory casts the Object result to the interface's CharSequence");
    }

    @Test
    void primitiveResultLeavesTheReferenceAlone() {
        String oldDesc = "(Ljava/lang/String;Ljava/lang/Integer;)I";
        transformer.registerMethodRedirect(OLD, "count", oldDesc, HELPER, "count", HELPER_DESC);
        Handle original = new Handle(H_INVOKESTATIC, OLD, "count", oldDesc, false);
        byte[] caller = transformer.transformClass(caller("java/util/function/BiFunction", "apply", HELPER_DESC, original),
                CALLER + ".class");

        assertEquals(original, implementation(caller), "an Object result cannot stand for an int");
    }

    // ---- fixtures ----

    /** {@code static Iface bind() { return OldFactory::make; }} implementing {@code sam} on {@code iface}. */
    private static byte[] caller(String iface, String sam, String samDesc, Handle implementation) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, CALLER, null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "bind", "()L" + iface + ";", null, null);
        mv.visitCode();
        mv.visitInvokeDynamicInsn(sam, "()L" + iface + ";", METAFACTORY, Type.getType(samDesc), implementation,
                Type.getType(implementation.getDesc()));
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** {@code interface Maker { CharSequence make(String id, Integer count); }} */
    private static byte[] maker() {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(V17, ACC_PUBLIC | ACC_ABSTRACT | ACC_INTERFACE, MAKER, null, "java/lang/Object", null);
        cw.visitMethod(ACC_PUBLIC | ACC_ABSTRACT, "make", OLD_DESC, null, null).visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** {@code static Object make(Object id, Object count) { return id; }} */
    private static byte[] helper() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, HELPER, null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "make", HELPER_DESC, null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    // The old factory class is never defined, so the reference links only if it was retargeted.
    private ClassLoader load(byte[] caller) {
        Map<String, byte[]> classes = Map.of(CALLER.replace('/', '.'), caller, HELPER.replace('/', '.'), helper(),
                MAKER.replace('/', '.'), maker());
        return new ClassLoader(getClass().getClassLoader()) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                byte[] bytes = classes.get(name);
                if (bytes == null) throw new ClassNotFoundException(name);
                return defineClass(name, bytes, 0, bytes.length);
            }
        };
    }

    private static Handle implementation(byte[] caller) {
        ClassNode node = new ClassNode();
        new ClassReader(caller).accept(node, 0);
        for (var insn : node.methods.stream().filter(m -> m.name.equals("bind")).findFirst().orElseThrow().instructions) {
            if (insn instanceof InvokeDynamicInsnNode indy) return (Handle) indy.bsmArgs[1];
        }
        throw new AssertionError("no method reference in " + CALLER);
    }
}
