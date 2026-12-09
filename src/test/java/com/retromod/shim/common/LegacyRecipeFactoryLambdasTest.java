/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.util.CheckClassAdapter;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** Farmer's Delight's 1.20.1 special recipe factory, a constructor reference that also takes the id, on 1.20.2 to 1.21.11. */
class LegacyRecipeFactoryLambdasTest {

    private static final String CRAFTING = "net/minecraft/world/item/crafting/";
    private static final String ID = "net/minecraft/resources/Identifier";
    private static final String CATEGORY = CRAFTING + "CraftingBookCategory";
    private static final String RECIPE = CRAFTING + "CraftingRecipe";
    private static final String FACTORY = LegacyRecipeFactoryLambdas.FACTORIES.get(1);
    private static final String MOD_RECIPE = "mod/FoodServingRecipe";
    private static final String MOD_REGISTRY = "mod/ModRecipeSerializers";

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();

    @AfterEach
    void reset() {
        transformer.clearRedirectsForTesting();
    }

    @Test
    @DisplayName("a readable host names its one-argument factory; offline the version picks the 1.20.2 or the 1.21.11 name")
    void findsTheHostFactory() {
        ClassNode recipe = new ClassNode();
        for (String factory : LegacyRecipeFactoryLambdas.FACTORIES) {
            Map<String, ClassNode> host = Map.of(CRAFTING + "Recipe", recipe, factory, factoryNode());
            assertEquals(factory, LegacyRecipeFactoryLambdas.hostFactory(host::get, "26.3"), "the host's own factory decides");
        }
        assertNull(LegacyRecipeFactoryLambdas.hostFactory(Map.of(CRAFTING + "Recipe", recipe)::get, "1.21.4"),
                "a readable 26.x host has neither factory");
        assertEquals(LegacyRecipeFactoryLambdas.FACTORIES.get(0), LegacyRecipeFactoryLambdas.hostFactory(name -> null, "1.21.4"));
        assertEquals(FACTORY, LegacyRecipeFactoryLambdas.hostFactory(name -> null, "1.21.11"));
        assertNull(LegacyRecipeFactoryLambdas.hostFactory(name -> null, "1.20.1"));
        assertNull(LegacyRecipeFactoryLambdas.hostFactory(name -> null, "26.1"));
    }

    @Test
    @DisplayName("the adapter implements the host factory and verifies")
    void adapterVerifies() {
        byte[] adapter = LegacyRecipeFactoryLambdas.generate(FACTORY);
        ClassNode node = new ClassNode();
        new ClassReader(adapter).accept(node, 0);
        assertEquals(java.util.List.of(FACTORY), node.interfaces);
        new ClassReader(adapter).accept(new CheckClassAdapter(new ClassWriter(0), false), 0);
    }

    @Test
    @DisplayName("an old two-argument factory lambda, run through the transform, builds the recipe from the category alone")
    void oldLambdaBuildsTheRecipe() throws Exception {
        transformer.clearRedirectsForTesting();
        LegacyRecipeFactoryLambdas.register(transformer, name -> null, "1.21.11");
        byte[] registry = transformer.transformClass(modRegistry(), MOD_REGISTRY);

        Map<String, byte[]> classes = new HashMap<>();
        classes.put(ID, plainClass(ID, false));
        classes.put(CATEGORY, plainClass(CATEGORY, false));
        classes.put(RECIPE, plainClass(RECIPE, true));
        classes.put(FACTORY, factoryInterface());
        classes.put(MOD_RECIPE, modRecipe());
        classes.put(MOD_REGISTRY, registry);
        classes.put(LegacyRecipeFactoryLambdas.ADAPTER, transformer.getSyntheticClasses().get(LegacyRecipeFactoryLambdas.ADAPTER));
        // Child first, so these stand-ins win over any compile-only stub of the same name.
        ClassLoader loader = new ClassLoader(getClass().getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                byte[] bytes = classes.get(name.replace('.', '/'));
                if (bytes == null) return super.loadClass(name, resolve);
                synchronized (getClassLoadingLock(name)) {
                    Class<?> found = findLoadedClass(name);
                    return found != null ? found : defineClass(name, bytes, 0, bytes.length);
                }
            }
        };

        Object factory = loader.loadClass(MOD_REGISTRY.replace('/', '.')).getMethod("factory").invoke(null);
        Class<?> categoryType = loader.loadClass(CATEGORY.replace('/', '.'));
        Object category = categoryType.getConstructor().newInstance();
        Object recipe = loader.loadClass(FACTORY.replace('/', '.')).getMethod("create", categoryType).invoke(factory, category);
        assertSame(category, recipe.getClass().getField("category").get(recipe), "the recipe is built with the category it was given");
    }

    private static ClassNode factoryNode() {
        ClassNode node = new ClassNode();
        node.methods.add(new MethodNode(ACC_PUBLIC | ACC_ABSTRACT, "create", LegacyRecipeFactoryLambdas.NEW_CREATE, null, null));
        return node;
    }

    /** {@code static Factory factory() { return FoodServingRecipe::new; }} as 1.20.1 compiled it, with the id first. */
    private static byte[] modRegistry() {
        String oldCreate = "(L" + ID + ";L" + CATEGORY + ";)L" + RECIPE + ";";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, MOD_REGISTRY, null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "factory", "()Ljava/lang/Object;", null, null);
        mv.visitCode();
        Handle metafactory = new Handle(H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory",
                "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                        + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)"
                        + "Ljava/lang/invoke/CallSite;", false);
        mv.visitInvokeDynamicInsn("create", "()L" + FACTORY + ";", metafactory, Type.getType(oldCreate),
                new Handle(H_NEWINVOKESPECIAL, MOD_RECIPE, "<init>", "(L" + ID + ";L" + CATEGORY + ";)V", false),
                Type.getType("(L" + ID + ";L" + CATEGORY + ";)L" + MOD_RECIPE + ";"));
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** {@code class FoodServingRecipe implements CraftingRecipe { public Object category; FoodServingRecipe(id, category) } }. */
    private static byte[] modRecipe() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, MOD_RECIPE, null, "java/lang/Object", new String[]{RECIPE});
        cw.visitField(ACC_PUBLIC, "category", "Ljava/lang/Object;", null, null).visitEnd();
        MethodVisitor init = cw.visitMethod(ACC_PUBLIC, "<init>", "(L" + ID + ";L" + CATEGORY + ";)V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(ALOAD, 0);
        init.visitVarInsn(ALOAD, 2);
        init.visitFieldInsn(PUTFIELD, MOD_RECIPE, "category", "Ljava/lang/Object;");
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] factoryInterface() {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(V17, ACC_PUBLIC | ACC_INTERFACE | ACC_ABSTRACT, FACTORY, null, "java/lang/Object", null);
        cw.visitMethod(ACC_PUBLIC | ACC_ABSTRACT, "create", LegacyRecipeFactoryLambdas.NEW_CREATE, null, null).visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** A stand-in host class with a public no-argument constructor, or an empty interface. */
    private static byte[] plainClass(String name, boolean isInterface) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, isInterface ? ACC_PUBLIC | ACC_INTERFACE | ACC_ABSTRACT : ACC_PUBLIC | ACC_SUPER, name, null,
                "java/lang/Object", null);
        if (!isInterface) {
            MethodVisitor init = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(ALOAD, 0);
            init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitInsn(RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }
}
