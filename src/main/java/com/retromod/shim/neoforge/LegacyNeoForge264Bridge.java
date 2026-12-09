/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import com.retromod.core.RetromodTransformer;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;

import static org.objectweb.asm.Opcodes.*;

/** NeoForge 26.4's registry and loader changes, for mods built for 26.3. */
public final class LegacyNeoForge264Bridge {

    static final String DEFERRED_HOLDER = "net/neoforged/neoforge/registries/DeferredHolder";
    static final String DEFERRED_REGISTER = "net/neoforged/neoforge/registries/DeferredRegister";
    static final String HELPER = "com/retromod/generated/LegacyDeferredRegistries264";
    private static final String KEY = "net/minecraft/resources/ResourceKey";
    private static final String ID = "net/minecraft/resources/Identifier";
    private static final String L_KEY = "L" + KEY + ";";
    private static final String L_ID = "L" + ID + ";";
    private static final String L_HOLDER = "L" + DEFERRED_HOLDER + ";";
    private static final String L_REGISTER = "L" + DEFERRED_REGISTER + ";";

    private LegacyNeoForge264Bridge() {}

    public static void register(RetromodTransformer t) {
        // A holder takes its registry's key as well as its own; an old call derives the first from the second.
        t.registerSuperConstructorAdapter(DEFERRED_HOLDER, "(" + L_KEY + ")V", "(" + L_KEY + L_KEY + ")V", mv -> {
            mv.visitInsn(DUP);
            mv.visitMethodInsn(INVOKEVIRTUAL, KEY, "registryKey", "()" + L_KEY, false);
            mv.visitInsn(SWAP);
        });
        t.registerSyntheticClass(HELPER, generateHelper());
        t.registerMethodRedirect(DEFERRED_HOLDER, "create", "(" + L_KEY + ")" + L_HOLDER,
                HELPER, "create", "(" + L_KEY + ")" + L_HOLDER);
        t.registerMethodRedirect(DEFERRED_HOLDER, "create", "(" + L_ID + L_ID + ")" + L_HOLDER,
                HELPER, "create", "(" + L_ID + L_ID + ")" + L_HOLDER);
        t.registerMethodRedirect(DEFERRED_REGISTER, "create", "(" + L_ID + "Ljava/lang/String;)" + L_REGISTER,
                HELPER, "register", "(" + L_ID + "Ljava/lang/String;)" + L_REGISTER);
        // The holder is a Holder.Reference now, whose key() answers what getKey() did.
        t.registerMethodRedirect(DEFERRED_HOLDER, "getKey", "()" + L_KEY, DEFERRED_HOLDER, "key", "()" + L_KEY);
        // The version checker moved from FML into NeoForge with the same nested types.
        for (String suffix : new String[] {"", "$CheckResult", "$Status"}) {
            t.registerClassRedirect("net/neoforged/fml/VersionChecker" + suffix,
                    "net/neoforged/neoforge/common/VersionChecker" + suffix);
        }
    }

    /** The removed single-key and by-name factories, rebuilt on the two-key ones. */
    public static byte[] generateHelper() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, HELPER, null, "java/lang/Object", null);

        // create(key): DeferredHolder.create(key.registryKey(), key)
        MethodVisitor byKey = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "create", "(" + L_KEY + ")" + L_HOLDER, null, null);
        byKey.visitCode();
        byKey.visitVarInsn(ALOAD, 0);
        byKey.visitMethodInsn(INVOKEVIRTUAL, KEY, "registryKey", "()" + L_KEY, false);
        byKey.visitVarInsn(ALOAD, 0);
        byKey.visitMethodInsn(INVOKESTATIC, DEFERRED_HOLDER, "create", "(" + L_KEY + L_KEY + ")" + L_HOLDER, false);
        byKey.visitInsn(ARETURN);
        byKey.visitMaxs(0, 0);
        byKey.visitEnd();

        // create(registryName, valueName): the registry key, then the value's key inside it.
        MethodVisitor byName = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "create", "(" + L_ID + L_ID + ")" + L_HOLDER, null, null);
        byName.visitCode();
        byName.visitVarInsn(ALOAD, 0);
        byName.visitMethodInsn(INVOKESTATIC, KEY, "createRegistryKey", "(" + L_ID + ")" + L_KEY, false);
        byName.visitVarInsn(ASTORE, 2);
        byName.visitVarInsn(ALOAD, 2);
        byName.visitVarInsn(ALOAD, 2);
        byName.visitVarInsn(ALOAD, 1);
        byName.visitMethodInsn(INVOKESTATIC, KEY, "create", "(" + L_KEY + L_ID + ")" + L_KEY, false);
        byName.visitMethodInsn(INVOKESTATIC, DEFERRED_HOLDER, "create", "(" + L_KEY + L_KEY + ")" + L_HOLDER, false);
        byName.visitInsn(ARETURN);
        byName.visitMaxs(0, 0);
        byName.visitEnd();

        // register(registryName, namespace): DeferredRegister.create(the registry's key, namespace)
        MethodVisitor register = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "register",
                "(" + L_ID + "Ljava/lang/String;)" + L_REGISTER, null, null);
        register.visitCode();
        register.visitVarInsn(ALOAD, 0);
        register.visitMethodInsn(INVOKESTATIC, KEY, "createRegistryKey", "(" + L_ID + ")" + L_KEY, false);
        register.visitVarInsn(ALOAD, 1);
        register.visitMethodInsn(INVOKESTATIC, DEFERRED_REGISTER, "create", "(" + L_KEY + "Ljava/lang/String;)" + L_REGISTER, false);
        register.visitInsn(ARETURN);
        register.visitMaxs(0, 0);
        register.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }
}
