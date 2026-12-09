/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * #440: Envelope clears keys from an entity tag with {@code keys.forEach(tag::remove)}. 1.21.11 made
 * {@code CompoundTag.remove(String)} return the removed tag, which a call drops with a POP, but the
 * method reference kept the void descriptor and failed to link on 26.3.
 */
class MethodReferenceDroppedResultTest {

    private static final String TAG = "test/host/Tag";
    private static final String OLD = "(Ljava/lang/String;)V";
    private static final String NEW = "(Ljava/lang/String;)Ltest/host/Value;";
    private static final Handle METAFACTORY = new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory",
            "metafactory", "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                    + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)"
                    + "Ljava/lang/invoke/CallSite;", false);

    private RetromodTransformer transformer;

    @BeforeEach
    void setUp() {
        transformer = RetromodTransformer.getInstance();
        transformer.clearRedirectsForTesting();
        transformer.registerConvertingRedirect(TAG, "remove", OLD, TAG, "remove", NEW, 0, Opcodes.POP);
    }

    @AfterEach
    void tearDown() {
        transformer.clearRedirectsForTesting();
    }

    @Test
    @DisplayName("tag::remove as a Consumer names the method that returns the removed tag")
    void consumerReferenceTakesTheNewDescriptor() {
        Handle handle = referenceIn("java/util/function/Consumer", "accept", "(Ljava/lang/Object;)V", "(Ljava/lang/String;)V");
        assertEquals(NEW, handle.getDesc(), "the lambda returns nothing, so the removed tag is simply dropped");
    }

    @Test
    @DisplayName("a reference whose lambda returns a value keeps its descriptor, since there is no result to drop")
    void valueReturningReferenceIsLeftAlone() {
        Handle handle = referenceIn("java/util/function/Function", "apply", "(Ljava/lang/Object;)Ljava/lang/Object;",
                "(Ljava/lang/String;)Ljava/lang/Object;");
        assertEquals(OLD, handle.getDesc());
    }

    /** A class whose one method builds {@code tag::remove} as the given functional interface, transformed. */
    private Handle referenceIn(String iface, String sam, String erased, String instantiated) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, "test/mod/Keys", null, "java/lang/Object", null);
        MethodVisitor m = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "clear", "(L" + TAG + ";)Ljava/lang/Object;", null, null);
        m.visitCode();
        m.visitVarInsn(Opcodes.ALOAD, 0);
        m.visitInvokeDynamicInsn(sam, "(L" + TAG + ";)L" + iface + ";", METAFACTORY, Type.getType(erased),
                new Handle(Opcodes.H_INVOKEVIRTUAL, TAG, "remove", OLD, false), Type.getType(instantiated));
        m.visitInsn(Opcodes.ARETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();
        cw.visitEnd();
        ClassNode out = new ClassNode();
        new ClassReader(transformer.transformClass(cw.toByteArray(), "test/mod/Keys")).accept(out, 0);
        for (AbstractInsnNode insn : out.methods.get(0).instructions) {
            if (insn instanceof InvokeDynamicInsnNode indy) return (Handle) indy.bsmArgs[1];
        }
        throw new AssertionError("no method reference left");
    }
}
