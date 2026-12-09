/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.forge;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** On Forge 26.2's EventBus 7, an old mod's items join vanilla tabs and its own old tabs are registered. */
@Timeout(60)
class LegacyCreativeTabEventBus7Test {

    private static final String HELPER = "com.retromod.shim.forge.embedded.LegacyCreativeTabContents";
    private static final String ITEM = "net/minecraft/world/item/Item";
    private static final String EVENT_BUS = "net/minecraftforge/eventbus/api/bus/EventBus";
    private static final String BUS_GROUP = "net/minecraftforge/eventbus/api/bus/BusGroup";
    private static final String BUILD = "net/minecraftforge/event/BuildCreativeModeTabContentsEvent";
    private static final String REGISTER = "net/minecraftforge/registries/RegisterEvent";
    private static final String KEY = "net/minecraft/resources/ResourceKey";
    private static final String ID = "net/minecraft/resources/Identifier";

    @Test
    @DisplayName("the vanilla tab listing and the old tab registration both reach EventBus 7, which has no IEventBus")
    @SuppressWarnings("unchecked")
    void eventBus7HearsBothEvents() throws Exception {
        ClassLoader host = forge262();
        Class<?> helper = host.loadClass(HELPER);
        Object item = host.loadClass("test.OldItem").getConstructor().newInstance();
        Object properties = new Object();
        Object misc = "the ingredients tab";
        helper.getMethod("tag", Object.class, Object.class).invoke(null, properties, misc);
        helper.getMethod("claim", Object.class, Object.class).invoke(null, item, properties);

        // Reading TAB_MISC marks the vanilla tab, which listens on the contents event's static BUS.
        helper.getMethod("vanilla", Object.class).invoke(null, misc);
        Object contentsBus = host.loadClass(BUILD.replace('/', '.')).getField("BUS").get(null);
        List<Consumer<Object>> contentsListeners = (List<Consumer<Object>>) contentsBus.getClass().getField("listeners").get(contentsBus);
        assertEquals(1, contentsListeners.size(), "Forge 26.2 has no IEventBus, so the listener goes on the event's BUS");
        Object event = host.loadClass(BUILD.replace('/', '.')).getConstructor(Object.class).newInstance(misc);
        contentsListeners.get(0).accept(event);
        assertEquals(List.of(item), event.getClass().getField("accepted").get(event), "the item tagged with TAB_MISC joins the tab");

        // An old tab, constructed while its mod loads, is registered through RegisterEvent's bus in the mod's bus group.
        helper.getMethod("created", Object.class, String.class).invoke(null, "an old tab", "my_tab");
        Object registerBus = host.loadClass(REGISTER.replace('/', '.')).getField("MOD_BUS").get(null);
        List<Consumer<Object>> registerListeners = (List<Consumer<Object>>) registerBus.getClass().getField("listeners").get(registerBus);
        assertEquals(1, registerListeners.size());
        Object register = host.loadClass(REGISTER.replace('/', '.')).getConstructor().newInstance();
        registerListeners.get(0).accept(register);
        assertEquals(List.of("oldmod:my_tab"), register.getClass().getField("registered").get(register));
    }

    /** Forge 26.2's shapes as far as the helper reads them, with the helper defined beside them. */
    private static ClassLoader forge262() {
        Map<String, byte[]> classes = new HashMap<>();
        classes.put(ITEM, plainClass(ITEM));
        classes.put("test/OldItem", subclass("test/OldItem", ITEM));
        classes.put(BUS_GROUP, plainClass(BUS_GROUP));
        ClassWriter bus = new ClassWriter(0);
        bus.visit(V17, ACC_PUBLIC | ACC_INTERFACE | ACC_ABSTRACT, EVENT_BUS, null, "java/lang/Object", null);
        bus.visitMethod(ACC_PUBLIC | ACC_ABSTRACT, "addListener", "(Ljava/util/function/Consumer;)V", null, null).visitEnd();
        bus.visitEnd();
        classes.put(EVENT_BUS, bus.toByteArray());
        classes.put("test/Bus", busImpl());
        classes.put(BUILD, buildEvent());
        classes.put(KEY, keyClass());
        classes.put(ID, idClass());
        classes.put(REGISTER, registerEvent());
        classes.put("net/minecraftforge/fml/ModLoadingContext", context("net/minecraftforge/fml/ModLoadingContext", "getActiveNamespace",
                "()Ljava/lang/String;", "oldmod"));
        classes.put("net/minecraftforge/fml/javafmlmod/FMLJavaModLoadingContext", context(
                "net/minecraftforge/fml/javafmlmod/FMLJavaModLoadingContext", "getModBusGroup", "()L" + BUS_GROUP + ";", null));
        return new ClassLoader(LegacyCreativeTabEventBus7Test.class.getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                synchronized (getClassLoadingLock(name)) {
                    Class<?> loaded = findLoadedClass(name);
                    if (loaded != null) return loaded;
                    byte[] bytes = classes.get(name.replace('.', '/'));
                    // The helper and the lookup it calls are defined here, so their Class.forName sees this host.
                    if (bytes == null && (name.startsWith(HELPER) || name.startsWith("com.retromod.shim.common.embedded.LegacyPublicMethods"))) {
                        try (InputStream in = getParent().getResourceAsStream(name.replace('.', '/') + ".class")) {
                            bytes = in.readAllBytes();
                        } catch (Exception e) {
                            throw new ClassNotFoundException(name, e);
                        }
                    }
                    if (bytes == null) return super.loadClass(name, resolve);
                    return defineClass(name, bytes, 0, bytes.length);
                }
            }
        };
    }

    private static byte[] plainClass(String name) {
        return subclass(name, "java/lang/Object");
    }

    private static byte[] subclass(String name, String superName) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, name, null, superName, null);
        constructor(cw, superName);
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** {@code class Bus implements EventBus { public final List listeners; void addListener(Consumer) }} */
    private static byte[] busImpl() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, "test/Bus", null, "java/lang/Object", new String[]{EVENT_BUS});
        listField(cw, "test/Bus", "listeners");
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, "addListener", "(Ljava/util/function/Consumer;)V", null, null);
        mv.visitCode();
        addTo(mv, "test/Bus", "listeners", 1);
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** {@code BuildCreativeModeTabContentsEvent}: a static BUS, the tab, and accept(Item) into a list. */
    private static byte[] buildEvent() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, BUILD, null, "java/lang/Object", null);
        cw.visitField(ACC_PUBLIC | ACC_STATIC | ACC_FINAL, "BUS", "L" + EVENT_BUS + ";", null, null).visitEnd();
        cw.visitField(ACC_PUBLIC | ACC_FINAL, "tab", "Ljava/lang/Object;", null, null).visitEnd();
        cw.visitField(ACC_PUBLIC | ACC_FINAL, "accepted", "Ljava/util/List;", null, null).visitEnd();
        staticBus(cw, BUILD, "BUS");
        MethodVisitor init = cw.visitMethod(ACC_PUBLIC, "<init>", "(Ljava/lang/Object;)V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(ALOAD, 0);
        init.visitVarInsn(ALOAD, 1);
        init.visitFieldInsn(PUTFIELD, BUILD, "tab", "Ljava/lang/Object;");
        newList(init, BUILD, "accepted");
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        MethodVisitor tab = cw.visitMethod(ACC_PUBLIC, "getTab", "()Ljava/lang/Object;", null, null);
        tab.visitCode();
        tab.visitVarInsn(ALOAD, 0);
        tab.visitFieldInsn(GETFIELD, BUILD, "tab", "Ljava/lang/Object;");
        tab.visitInsn(ARETURN);
        tab.visitMaxs(0, 0);
        tab.visitEnd();
        MethodVisitor accept = cw.visitMethod(ACC_PUBLIC, "accept", "(L" + ITEM + ";)V", null, null);
        accept.visitCode();
        addTo(accept, BUILD, "accepted", 1);
        accept.visitInsn(RETURN);
        accept.visitMaxs(0, 0);
        accept.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** {@code ResourceKey}, whose text ends with the creative tab registry's id as the real one does. */
    private static byte[] keyClass() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, KEY, null, "java/lang/Object", null);
        constructor(cw, "java/lang/Object");
        MethodVisitor text = cw.visitMethod(ACC_PUBLIC, "toString", "()Ljava/lang/String;", null, null);
        text.visitCode();
        text.visitLdcInsn("ResourceKey[minecraft:root / minecraft:creative_mode_tab]");
        text.visitInsn(ARETURN);
        text.visitMaxs(0, 0);
        text.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** 26.1's {@code Identifier}, with only parse(String). */
    private static byte[] idClass() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, ID, null, "java/lang/Object", null);
        cw.visitField(ACC_PRIVATE | ACC_FINAL, "text", "Ljava/lang/String;", null, null).visitEnd();
        MethodVisitor init = cw.visitMethod(ACC_PRIVATE, "<init>", "(Ljava/lang/String;)V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(ALOAD, 0);
        init.visitVarInsn(ALOAD, 1);
        init.visitFieldInsn(PUTFIELD, ID, "text", "Ljava/lang/String;");
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        MethodVisitor parse = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "parse", "(Ljava/lang/String;)L" + ID + ";", null, null);
        parse.visitCode();
        parse.visitTypeInsn(NEW, ID);
        parse.visitInsn(DUP);
        parse.visitVarInsn(ALOAD, 0);
        parse.visitMethodInsn(INVOKESPECIAL, ID, "<init>", "(Ljava/lang/String;)V", false);
        parse.visitInsn(ARETURN);
        parse.visitMaxs(0, 0);
        parse.visitEnd();
        MethodVisitor text = cw.visitMethod(ACC_PUBLIC, "toString", "()Ljava/lang/String;", null, null);
        text.visitCode();
        text.visitVarInsn(ALOAD, 0);
        text.visitFieldInsn(GETFIELD, ID, "text", "Ljava/lang/String;");
        text.visitInsn(ARETURN);
        text.visitMaxs(0, 0);
        text.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** {@code RegisterEvent}: static getBus(BusGroup) answers MOD_BUS, and register records each id. */
    private static byte[] registerEvent() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, REGISTER, null, "java/lang/Object", null);
        cw.visitField(ACC_PUBLIC | ACC_STATIC | ACC_FINAL, "MOD_BUS", "L" + EVENT_BUS + ";", null, null).visitEnd();
        cw.visitField(ACC_PUBLIC | ACC_FINAL, "registered", "Ljava/util/List;", null, null).visitEnd();
        staticBus(cw, REGISTER, "MOD_BUS");
        MethodVisitor init = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        newList(init, REGISTER, "registered");
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        MethodVisitor getBus = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "getBus", "(L" + BUS_GROUP + ";)L" + EVENT_BUS + ";", null, null);
        getBus.visitCode();
        getBus.visitFieldInsn(GETSTATIC, REGISTER, "MOD_BUS", "L" + EVENT_BUS + ";");
        getBus.visitInsn(ARETURN);
        getBus.visitMaxs(0, 0);
        getBus.visitEnd();
        MethodVisitor key = cw.visitMethod(ACC_PUBLIC, "getRegistryKey", "()L" + KEY + ";", null, null);
        key.visitCode();
        key.visitTypeInsn(NEW, KEY);
        key.visitInsn(DUP);
        key.visitMethodInsn(INVOKESPECIAL, KEY, "<init>", "()V", false);
        key.visitInsn(ARETURN);
        key.visitMaxs(0, 0);
        key.visitEnd();
        MethodVisitor register = cw.visitMethod(ACC_PUBLIC, "register",
                "(L" + KEY + ";L" + ID + ";Ljava/util/function/Supplier;)V", null, null);
        register.visitCode();
        register.visitVarInsn(ALOAD, 0);
        register.visitFieldInsn(GETFIELD, REGISTER, "registered", "Ljava/util/List;");
        register.visitVarInsn(ALOAD, 2);
        register.visitMethodInsn(INVOKEVIRTUAL, "java/lang/Object", "toString", "()Ljava/lang/String;", false);
        register.visitMethodInsn(INVOKEINTERFACE, "java/util/List", "add", "(Ljava/lang/Object;)Z", true);
        register.visitInsn(POP);
        register.visitInsn(RETURN);
        register.visitMaxs(0, 0);
        register.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** A loading context with a static get() and one getter; the bus group getter answers a new group. */
    private static byte[] context(String name, String getter, String desc, String answer) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, name, null, "java/lang/Object", null);
        constructor(cw, "java/lang/Object");
        MethodVisitor get = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "get", "()L" + name + ";", null, null);
        get.visitCode();
        get.visitTypeInsn(NEW, name);
        get.visitInsn(DUP);
        get.visitMethodInsn(INVOKESPECIAL, name, "<init>", "()V", false);
        get.visitInsn(ARETURN);
        get.visitMaxs(0, 0);
        get.visitEnd();
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, getter, desc, null, null);
        mv.visitCode();
        if (answer != null) {
            mv.visitLdcInsn(answer);
        } else {
            mv.visitTypeInsn(NEW, BUS_GROUP);
            mv.visitInsn(DUP);
            mv.visitMethodInsn(INVOKESPECIAL, BUS_GROUP, "<init>", "()V", false);
        }
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void staticBus(ClassWriter cw, String owner, String field) {
        MethodVisitor clinit = cw.visitMethod(ACC_STATIC, "<clinit>", "()V", null, null);
        clinit.visitCode();
        clinit.visitTypeInsn(NEW, "test/Bus");
        clinit.visitInsn(DUP);
        clinit.visitMethodInsn(INVOKESPECIAL, "test/Bus", "<init>", "()V", false);
        clinit.visitFieldInsn(PUTSTATIC, owner, field, "L" + EVENT_BUS + ";");
        clinit.visitInsn(RETURN);
        clinit.visitMaxs(0, 0);
        clinit.visitEnd();
    }

    private static void listField(ClassWriter cw, String owner, String field) {
        cw.visitField(ACC_PUBLIC | ACC_FINAL, field, "Ljava/util/List;", null, null).visitEnd();
        MethodVisitor init = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        newList(init, owner, field);
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
    }

    private static void newList(MethodVisitor mv, String owner, String field) {
        mv.visitVarInsn(ALOAD, 0);
        mv.visitTypeInsn(NEW, "java/util/ArrayList");
        mv.visitInsn(DUP);
        mv.visitMethodInsn(INVOKESPECIAL, "java/util/ArrayList", "<init>", "()V", false);
        mv.visitFieldInsn(PUTFIELD, owner, field, "Ljava/util/List;");
    }

    private static void addTo(MethodVisitor mv, String owner, String field, int local) {
        mv.visitVarInsn(ALOAD, 0);
        mv.visitFieldInsn(GETFIELD, owner, field, "Ljava/util/List;");
        mv.visitVarInsn(ALOAD, local);
        mv.visitMethodInsn(INVOKEINTERFACE, "java/util/List", "add", "(Ljava/lang/Object;)Z", true);
        mv.visitInsn(POP);
    }

    private static void constructor(ClassWriter cw, String superName) {
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitMethodInsn(INVOKESPECIAL, superName, "<init>", "()V", false);
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }
}
