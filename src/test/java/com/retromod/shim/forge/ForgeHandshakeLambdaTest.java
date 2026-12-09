/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.forge;

import com.retromod.core.RetromodTransformer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Type;

import java.util.function.BiConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** A login handler lambda compiled against Forge 1.20.1's HandshakeHandler runs through Retromod's stand-in. */
public class ForgeHandshakeLambdaTest {

    private static final String HANDSHAKE = "net/minecraftforge/network/HandshakeHandler";
    private static final String CONSUMER = HANDSHAKE + "$HandshakeConsumer";
    // Forge 1.20.1 bound the message to IntSupplier, so javac gives the lambda this erased signature.
    private static final String OLD_ACCEPT = "(L" + HANDSHAKE + ";Ljava/util/function/IntSupplier;Ljava/util/function/Supplier;)V";
    private static final String MOD_CLASS = "probe/LoginHandlers";

    /** How many times the mod's lambda body ran. */
    public static volatile int calls;

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();

    @BeforeEach
    void registerBridge() {
        transformer.clearRedirectsForTesting();
        Forge_1_20_to_NeoForge_1_21.registerNetworkBridge(transformer);
        calls = 0;
    }

    @AfterEach
    void tearDown() {
        transformer.clearRedirectsForTesting();
    }

    @Test
    @DisplayName("an old indexFirst lambda keeps implementing the handshake consumer after the redirect")
    void oldLambdaRunsThroughIndexFirst() throws ReflectiveOperationException {
        byte[] transformed = transformer.transformClass(oldModClass(), MOD_CLASS + ".class");
        Class<?> loaded = new ClassLoader(getClass().getClassLoader()) {
            Class<?> define(byte[] bytes) {
                return defineClass(MOD_CLASS.replace('/', '.'), bytes, 0, bytes.length);
            }
        }.define(transformed);

        @SuppressWarnings("unchecked")
        BiConsumer<Object, Supplier<?>> handler = (BiConsumer<Object, Supplier<?>>) loaded.getMethod("make").invoke(null);
        IntSupplier message = () -> 1;
        assertDoesNotThrow(() -> handler.accept(message, () -> null),
                "an AbstractMethodError here kicks every client of a mod with a HandshakeHandler login handler");

        assertEquals(1, calls, "the mod's own handler body ran");
    }

    /** A mod class whose make() returns HandshakeHandler.indexFirst of a lambda, as javac compiled it for Forge 1.20.1. */
    private static byte[] oldModClass() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, MOD_CLASS, null, "java/lang/Object", null);

        MethodVisitor make = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "make", "()Ljava/util/function/BiConsumer;", null, null);
        make.visitCode();
        Handle metafactory = new Handle(H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory",
                "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                        + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)"
                        + "Ljava/lang/invoke/CallSite;", false);
        make.visitInvokeDynamicInsn("accept", "()L" + CONSUMER + ";", metafactory, Type.getType(OLD_ACCEPT),
                new Handle(H_INVOKESTATIC, MOD_CLASS, "lambda$make$0", OLD_ACCEPT, false), Type.getType(OLD_ACCEPT));
        make.visitMethodInsn(INVOKESTATIC, HANDSHAKE, "indexFirst", "(L" + CONSUMER + ";)Ljava/util/function/BiConsumer;", false);
        make.visitInsn(ARETURN);
        make.visitMaxs(0, 0);
        make.visitEnd();

        // The lambda body counts its calls on this test class.
        String counter = Type.getInternalName(ForgeHandshakeLambdaTest.class);
        MethodVisitor body = cw.visitMethod(ACC_PRIVATE | ACC_STATIC | ACC_SYNTHETIC, "lambda$make$0", OLD_ACCEPT, null, null);
        body.visitCode();
        body.visitFieldInsn(GETSTATIC, counter, "calls", "I");
        body.visitInsn(ICONST_1);
        body.visitInsn(IADD);
        body.visitFieldInsn(PUTSTATIC, counter, "calls", "I");
        body.visitInsn(RETURN);
        body.visitMaxs(0, 0);
        body.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }
}
