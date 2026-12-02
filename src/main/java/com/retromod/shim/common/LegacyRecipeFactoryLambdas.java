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
import org.objectweb.asm.tree.ClassNode;

import java.util.List;

import static org.objectweb.asm.Opcodes.*;

/** Builds a 1.20.1 special recipe factory lambda, which also took the recipe id, as the host's one-argument factory. */
public final class LegacyRecipeFactoryLambdas {

    static final String ADAPTER = "com/retromod/generated/LegacyRecipeFactoryAdapter";
    private static final String CRAFTING = "net/minecraft/world/item/crafting/";
    private static final String CATEGORY = CRAFTING + "CraftingBookCategory";
    private static final String RECIPE = CRAFTING + "CraftingRecipe";
    // 1.20.2 to 1.21.10 name the factory on SimpleCraftingRecipeSerializer, 1.21.11 on CustomRecipe.Serializer.
    static final List<String> FACTORIES = List.of(CRAFTING + "SimpleCraftingRecipeSerializer$Factory",
            CRAFTING + "CustomRecipe$Serializer$Factory");
    private static final List<String> IDS = List.of("net/minecraft/resources/ResourceLocation",
            "net/minecraft/resources/Identifier");
    static final String NEW_CREATE = "(L" + CATEGORY + ";)L" + RECIPE + ";";
    private static final String BI_FUNCTION = "java/util/function/BiFunction";

    private LegacyRecipeFactoryLambdas() {}

    /** Registers where the host's factory takes only the book category, 1.20.2 to 1.21.11. */
    public static void register(RetromodTransformer t) {
        register(t, ClassResourceInspector::read, RetromodVersion.TARGET_MC_VERSION);
    }

    static void register(RetromodTransformer t, java.util.function.Function<String, ClassNode> hostClasses, String hostVersion) {
        String host = hostFactory(hostClasses, hostVersion);
        if (host == null) return;
        if (!t.getSyntheticClasses().containsKey(ADAPTER)) t.registerSyntheticClass(ADAPTER, generate(host));
        // The lambda is built as a BiFunction of the id and the category, and the adapter passes no id.
        for (String factory : FACTORIES) {
            for (String id : IDS) {
                t.registerLambdaAdapter(factory, "create", "(L" + id + ";L" + CATEGORY + ";)L" + RECIPE + ";",
                        new RetromodTransformer.LambdaAdapter(BI_FUNCTION, "apply",
                                "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
                                ADAPTER, "factory", "(L" + BI_FUNCTION + ";)L" + host + ";"));
            }
        }
    }

    /** The host's factory interface whose create takes only the book category, or null; offline, from the version. */
    static String hostFactory(java.util.function.Function<String, ClassNode> host, String hostVersion) {
        // Every host has Recipe, so a host without it is not readable, as offline without --mc-jar.
        if (host.apply(CRAFTING + "Recipe") == null) return offlineFactory(hostVersion);
        for (String factory : FACTORIES) {
            ClassNode node = host.apply(factory);
            if (node != null && node.methods.stream().anyMatch(m -> m.name.equals("create") && m.desc.equals(NEW_CREATE))) {
                return factory;
            }
        }
        return null;
    }

    /** 1.20.2 to 1.21.10 name the factory on SimpleCraftingRecipeSerializer, 1.21.11 on CustomRecipe.Serializer, and 26.1 has neither. */
    static String offlineFactory(String hostVersion) {
        if (hostVersion == null || RetromodVersion.compareMcVersions(hostVersion, "1.20.2") < 0
                || RetromodVersion.compareMcVersions(hostVersion, "26.1") >= 0) {
            return null;
        }
        return RetromodVersion.compareMcVersions(hostVersion, "1.21.11") >= 0 ? FACTORIES.get(1) : FACTORIES.get(0);
    }

    /** {@code class LegacyRecipeFactoryAdapter implements Factory { create(category) { return fn.apply(null, category); } }}. */
    static byte[] generate(String factory) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, ADAPTER, null, "java/lang/Object", new String[]{factory});
        cw.visitField(ACC_PRIVATE | ACC_FINAL, "fn", "L" + BI_FUNCTION + ";", null, null).visitEnd();

        MethodVisitor init = cw.visitMethod(ACC_PRIVATE, "<init>", "(L" + BI_FUNCTION + ";)V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(ALOAD, 0);
        init.visitVarInsn(ALOAD, 1);
        init.visitFieldInsn(PUTFIELD, ADAPTER, "fn", "L" + BI_FUNCTION + ";");
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        MethodVisitor wrap = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "factory", "(L" + BI_FUNCTION + ";)L" + factory + ";", null, null);
        wrap.visitCode();
        wrap.visitTypeInsn(NEW, ADAPTER);
        wrap.visitInsn(DUP);
        wrap.visitVarInsn(ALOAD, 0);
        wrap.visitMethodInsn(INVOKESPECIAL, ADAPTER, "<init>", "(L" + BI_FUNCTION + ";)V", false);
        wrap.visitInsn(ARETURN);
        wrap.visitMaxs(0, 0);
        wrap.visitEnd();

        // The recipe's id lives on its holder since 1.20.2, so the old constructor gets none.
        MethodVisitor create = cw.visitMethod(ACC_PUBLIC, "create", NEW_CREATE, null, null);
        create.visitCode();
        create.visitVarInsn(ALOAD, 0);
        create.visitFieldInsn(GETFIELD, ADAPTER, "fn", "L" + BI_FUNCTION + ";");
        create.visitInsn(ACONST_NULL);
        create.visitVarInsn(ALOAD, 1);
        create.visitMethodInsn(INVOKEINTERFACE, BI_FUNCTION, "apply",
                "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;", true);
        create.visitTypeInsn(CHECKCAST, RECIPE);
        create.visitInsn(ARETURN);
        create.visitMaxs(0, 0);
        create.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }
}
