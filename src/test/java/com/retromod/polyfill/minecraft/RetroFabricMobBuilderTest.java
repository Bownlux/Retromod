/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.polyfill.minecraft;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;

import java.lang.reflect.Field;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** An old Fabric mob builder's category, factory and default attributes reach the type it builds. */
class RetroFabricMobBuilderTest {

    private static final String BUILDER = "net/minecraft/world/entity/EntityType$Builder";
    private static final String KEY = "net/minecraft/resources/ResourceKey";

    @Test
    @DisplayName("each build of an old mob builder registers what it recorded for the type it built")
    void buildRunsTheRecordedWork() {
        Object builder = new Object();
        AtomicInteger asked = new AtomicInteger();
        Supplier<Object> attributes = () -> {
            asked.incrementAndGet();
            return new Object();
        };

        assertSame(builder, RetroFabricMobBuilder.defaultAttributes(builder, attributes), "the call keeps the chain going");
        assertEquals(0, asked.get(), "attributes belong to the built type, which does not exist yet");

        Object type = "built type";
        assertSame(type, RetroEntityTypeBuild.buildRecorded(builder, from -> type),
                "the type comes back even though no attribute registry exists in a test");
        assertEquals(1, asked.get(), "the build asks the mod's supplier, as Fabric API's build did");
        RetroEntityTypeBuild.buildRecorded(builder, from -> "second type");
        assertEquals(2, asked.get(), "Fabric API's build registered attributes for every type it built");
    }

    @Test
    @DisplayName("a builder without recorded work builds as it did")
    void plainBuilderIsUntouched() {
        Object builder = new Object();
        Object type = "plain type";
        assertSame(type, RetroEntityTypeBuild.buildRecorded(builder, from -> from == builder ? type : null));
        assertNull(RetroEntityTypeBuild.buildRecorded(new Object(), from -> null));
    }

    @Test
    @DisplayName("a keyed build takes the recorded category and factory from a new builder and leaves the old one's final fields alone")
    void keyedBuildUsesTheRecordedCategoryAndFactory() throws Exception {
        ClassLoader host = host();
        Class<?> builderClass = Class.forName(BUILDER.replace('/', '.'), true, host);
        Object key = Class.forName(KEY.replace('/', '.'), true, host).getConstructor().newInstance();
        Object nothing = "nothing factory";
        Object critter = "critter factory";
        // As createNothing(MISC) leaves it, plus a tracking range an old setter changed.
        Object builder = builderClass.getMethod("of", Object.class, Object.class).invoke(null, nothing, "MISC");
        set(builder, "canSpawnFarFromPlayer", true);
        set(builder, "clientTrackingRange", 10);

        RetroFabricMobBuilder.spawnGroup(builder, "MONSTER");
        RetroFabricMobBuilder.entityFactory(builder, critter);
        // The fake host's build returns the builder it was called on.
        Object built = RetroEntityTypeBuild.buildKeyed(builder, key);

        assertNotSame(builder, built, "the category and factory are final, so the type is built from a new builder");
        assertEquals(Map.of("factory", critter, "category", "MONSTER", "canSpawnFarFromPlayer", true, "clientTrackingRange", 10),
                fields(built), "the new builder keeps every other setting, the far-spawn flag included");
        assertEquals("MISC", fields(builder).get("category"), "no final field of the old builder is written");
        assertSame(key, get(built, "key"), "the build takes the mod's key");
    }

    @Test
    @DisplayName("a keyed build of a builder with nothing recorded builds that builder")
    void keyedBuildWithoutRecordedWork() throws Exception {
        ClassLoader host = host();
        Object builder = Class.forName(BUILDER.replace('/', '.'), true, host)
                .getMethod("of", Object.class, Object.class).invoke(null, "factory", "CREATURE");
        Object key = Class.forName(KEY.replace('/', '.'), true, host).getConstructor().newInstance();

        assertSame(builder, RetroEntityTypeBuild.buildKeyed(builder, key));
    }

    private static Map<String, Object> fields(Object builder) throws ReflectiveOperationException {
        return Map.of("factory", get(builder, "factory"), "category", get(builder, "category"),
                "canSpawnFarFromPlayer", get(builder, "canSpawnFarFromPlayer"), "clientTrackingRange", get(builder, "clientTrackingRange"));
    }

    private static Object get(Object builder, String name) throws ReflectiveOperationException {
        Field field = builder.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(builder);
    }

    private static void set(Object builder, String name, Object value) throws ReflectiveOperationException {
        Field field = builder.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(builder, value);
    }

    /** A host with a vanilla-shaped builder: final factory and category, plain settings, {@code of} and {@code build(key)}. */
    private static ClassLoader host() {
        byte[] key = keyClass();
        byte[] builder = builderClass();
        return new ClassLoader(RetroFabricMobBuilderTest.class.getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                synchronized (getClassLoadingLock(name)) {
                    Class<?> loaded = findLoadedClass(name);
                    if (loaded != null) return loaded;
                    if (name.equals(KEY.replace('/', '.'))) return defineClass(name, key, 0, key.length);
                    if (name.equals(BUILDER.replace('/', '.'))) return defineClass(name, builder, 0, builder.length);
                    return super.loadClass(name, resolve);
                }
            }
        };
    }

    private static byte[] keyClass() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, KEY, null, "java/lang/Object", null);
        MethodVisitor init = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] builderClass() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, BUILDER, null, "java/lang/Object", null);
        cw.visitField(ACC_PRIVATE | ACC_FINAL, "factory", "Ljava/lang/Object;", null, null).visitEnd();
        cw.visitField(ACC_PRIVATE | ACC_FINAL, "category", "Ljava/lang/Object;", null, null).visitEnd();
        cw.visitField(ACC_PRIVATE, "canSpawnFarFromPlayer", "Z", null, null).visitEnd();
        cw.visitField(ACC_PRIVATE, "clientTrackingRange", "I", null, null).visitEnd();
        cw.visitField(ACC_PRIVATE, "key", "Ljava/lang/Object;", null, null).visitEnd();

        MethodVisitor init = cw.visitMethod(ACC_PRIVATE, "<init>", "(Ljava/lang/Object;Ljava/lang/Object;)V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(ALOAD, 0);
        init.visitVarInsn(ALOAD, 1);
        init.visitFieldInsn(PUTFIELD, BUILDER, "factory", "Ljava/lang/Object;");
        init.visitVarInsn(ALOAD, 0);
        init.visitVarInsn(ALOAD, 2);
        init.visitFieldInsn(PUTFIELD, BUILDER, "category", "Ljava/lang/Object;");
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        MethodVisitor of = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "of", "(Ljava/lang/Object;Ljava/lang/Object;)L" + BUILDER + ";", null, null);
        of.visitCode();
        of.visitTypeInsn(NEW, BUILDER);
        of.visitInsn(DUP);
        of.visitVarInsn(ALOAD, 0);
        of.visitVarInsn(ALOAD, 1);
        of.visitMethodInsn(INVOKESPECIAL, BUILDER, "<init>", "(Ljava/lang/Object;Ljava/lang/Object;)V", false);
        of.visitInsn(ARETURN);
        of.visitMaxs(0, 0);
        of.visitEnd();

        // build(key) keeps the key and returns the builder, so a test can see what the type was built from.
        MethodVisitor build = cw.visitMethod(ACC_PUBLIC, "build", "(L" + KEY + ";)Ljava/lang/Object;", null, null);
        build.visitCode();
        build.visitVarInsn(ALOAD, 0);
        build.visitVarInsn(ALOAD, 1);
        build.visitFieldInsn(PUTFIELD, BUILDER, "key", "Ljava/lang/Object;");
        build.visitVarInsn(ALOAD, 0);
        build.visitInsn(ARETURN);
        build.visitMaxs(0, 0);
        build.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }
}
