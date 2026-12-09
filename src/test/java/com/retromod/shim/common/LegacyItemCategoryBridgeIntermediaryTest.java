/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.polyfill.fabric.FabricApiPolyfill;
import com.retromod.shim.fabric.Fabric_1_19_2_to_1_19_3;
import com.retromod.shim.forge.embedded.LegacyCreativeTabContents;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** A 1.16 to 1.19.2 Fabric mod's creative tab calls on Fabric 1.20 to 1.21.11, which run intermediary names. */
@Timeout(60)
class LegacyItemCategoryBridgeIntermediaryTest {

    private static final String TAB = "net/minecraft/class_1761";
    private static final String L_TAB = "L" + TAB + ";";
    private static final String ITEM = "net/minecraft/class_1792";
    private static final String PROPERTIES = "net/minecraft/class_1792$class_1793";
    private static final String L_PROPERTIES = "L" + PROPERTIES + ";";
    private static final String LIST = "net/minecraft/class_2371";
    private static final String BLOCK = "net/minecraft/class_2248";
    private static final String SETTINGS = "net/fabricmc/fabric/api/item/v1/FabricItemSettings";
    private static final String CALLS = LegacyItemCategoryBridge.CALLS;
    private static final String CONTENTS = "com/retromod/shim/forge/embedded/LegacyCreativeTabContents";

    private String savedTarget;
    private RetromodTransformer transformer;

    @BeforeEach
    void setUp() {
        savedTarget = RetromodVersion.TARGET_MC_VERSION;
        transformer = RetromodTransformer.getInstance();
        transformer.clearRedirectsForTesting();
    }

    @AfterEach
    void tearDown() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        transformer.clearRedirectsForTesting();
    }

    @ParameterizedTest(name = "host {0}")
    @ValueSource(strings = {"1.20.1", "1.21.1", "1.21.4", "1.21.11"})
    @DisplayName("an old item's tab, vanilla tab constant and category calls reach the bridge in intermediary names, and the item is claimed")
    void oldTabCallsTakeTheBridge(String host) throws Exception {
        RetromodVersion.TARGET_MC_VERSION = host;
        registerFabric();

        ClassNode out = read(transformer.transformClass(oldItems(PROPERTIES, "method_7892", L_PROPERTIES), "test/ModItems"));
        assertEquals(List.of(PROPERTIES + ".<init>", CALLS + ".TAB_MISC", CALLS + ".tab", ITEM + ".<init>", CONTENTS + ".claim"),
                calls(method(out, "make")), "1.19.3 removed method_7892 and field_7932, and the item has to join the tab it named");
        assertEquals(List.of(CALLS + ".getItemCategory"), calls(method(out, "category")));
        assertEquals(List.of(CALLS + ".allowedIn"), calls(method(out, "allowed")));
        assertTrue(transformer.isPostProcessEnabled(LegacyItemCategoryBridge.INTERMEDIARY_FLAG));
        verify(out);
    }

    @ParameterizedTest(name = "host {0}: {1}, {2}")
    @CsvSource({"1.20.1, <init>, method_10223", "1.21.1, method_60656, method_10223", "1.21.2, method_60656, method_63535",
            "1.21.11, method_60656, method_63535"})
    @DisplayName("the generated calls look a tab up in each host's intermediary names and name no Mojang class")
    void generatedCallsFollowTheHost(String host, String idCall, String get) throws Exception {
        byte[] bytes = LegacyItemCategoryBridge.generateCalls(host, LegacyItemCategoryBridge.INTERMEDIARY);
        ClassNode calls = read(bytes);
        verify(calls);
        List<String> lookup = calls(method(calls, "lookup"));
        assertTrue(lookup.contains("net/minecraft/class_2960." + idCall), "1.21 replaced the one-argument id constructor: " + lookup);
        assertTrue(lookup.contains("net/minecraft/class_2378." + get), "1.21.2 gave the value lookup a new id: " + lookup);
        FieldInsnNode registry = firstField(method(calls, "lookup"));
        assertEquals("net/minecraft/class_7923.field_44687", registry.owner + "." + registry.name);
        assertEquals(List.of("net/minecraft/class_2378.method_10206"), calls(method(calls, "getId")));
        String text = new String(bytes, StandardCharsets.ISO_8859_1);
        for (String mojang : new String[]{"net/minecraft/world/", "net/minecraft/core/", "net/minecraft/resources/"}) {
            assertFalse(text.contains(mojang), "an intermediary host has no " + mojang);
        }
    }

    @ParameterizedTest(name = "host {0}: FabricItemSettings removed {1}")
    @CsvSource({"1.20.1, false", "1.20.4, false", "1.20.5, true", "1.21.1, true"})
    @DisplayName("FabricItemSettings' group takes the bridge, and its durability calls only once Fabric API dropped the class in 1.20.5")
    void fabricItemSettingsFollowFabricApi(String host, boolean removed) throws Exception {
        RetromodVersion.TARGET_MC_VERSION = host;
        registerFabric();

        ClassNode out = read(transformer.transformClass(oldItems(SETTINGS, "group", "L" + SETTINGS + ";"), "test/ModItems"));
        List<String> calls = calls(method(out, "make"));
        assertTrue(calls.contains(CALLS + ".tab"), "Fabric API for 1.19.3 and newer has no FabricItemSettings.group: " + calls);
        assertTrue(calls.contains(CONTENTS + ".claim"), calls.toString());
        if (removed) {
            assertTrue(calls.contains(CALLS + ".maxDamageIfAbsent") && calls.contains(CALLS + ".durability"), calls.toString());
        } else {
            assertTrue(calls.contains(SETTINGS + ".maxDamageIfAbsent") && calls.contains(SETTINGS + ".maxDamage"),
                    "Fabric API for 1.20.4 still has both: " + calls);
        }
        verify(out);
    }

    @Test
    @DisplayName("old fillItemCategory calls on Item and Block go to the helpers by their intermediary ids, and a super call takes the default")
    void fillItemCategoryCallsGoToTheHelpers() {
        String desc = "(" + L_TAB + "L" + LIST + ";)V";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, "test/ModItem", null, ITEM, null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, "method_7850", desc, null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitVarInsn(ALOAD, 1);
        mv.visitVarInsn(ALOAD, 2);
        mv.visitMethodInsn(INVOKESPECIAL, ITEM, "method_7850", desc, false);
        mv.visitInsn(ACONST_NULL);
        mv.visitVarInsn(ALOAD, 1);
        mv.visitVarInsn(ALOAD, 2);
        mv.visitMethodInsn(INVOKEVIRTUAL, BLOCK, "method_9578", desc, false);
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();

        ClassNode out = read(LegacyItemCategoryBridge.apply(cw.toByteArray(), LegacyItemCategoryBridge.INTERMEDIARY));
        assertEquals(List.of(CALLS + ".fillItemCategory", CALLS + ".fillItemCategoryVirtual"), calls(method(out, "method_7850")));
        byte[] untouched = cw.toByteArray();
        assertSame(untouched, LegacyItemCategoryBridge.apply(untouched, LegacyItemCategoryBridge.MOJANG),
                "Mojang's names never match an intermediary call");
    }

    @Test
    @DisplayName("on 1.21.1 a settings subclass whose durability bridge calls its own maxDamage sets the durability once, as owo-lib's does")
    void settingsSubclassSuperCallsStayNonVirtual() throws Exception {
        RetromodVersion.TARGET_MC_VERSION = "1.21.1";
        registerFabric();
        byte[] settings = transformer.transformClass(owoLikeSettings(), "test/OwoLike");

        ClassNode out = read(settings);
        String self = "(I)Ltest/OwoLike;";
        assertEquals(List.of(CALLS + ".recordDurability", PROPERTIES + ".method_7895"), calls(method(out, "maxDamage", self)));
        assertEquals(List.of(CALLS + ".durabilityIfAbsent", PROPERTIES + ".method_7895"), calls(method(out, "maxDamageIfAbsent", self)));
        verify(out);

        Map<String, byte[]> classes = new HashMap<>();
        classes.put("test/OwoLike", settings);
        classes.put(PROPERTIES, recordingProperties());
        classes.put(CALLS, LegacyItemCategoryBridge.generateCalls("1.21.1", LegacyItemCategoryBridge.INTERMEDIARY));
        // The types the other generated methods name, which loading resolves.
        for (String type : new String[]{TAB, ITEM, LIST}) classes.put(type, stubClass(type));
        ClassLoader loader = loader(classes);
        Class<?> owo = loader.loadClass("test.OwoLike");
        assertEquals(250, durabilityAfter(owo, s -> owo.getMethod("maxDamage", int.class).invoke(s, 250)));
        assertEquals(100, durabilityAfter(owo, s -> {
            owo.getMethod("maxDamage", int.class).invoke(s, 100);
            owo.getMethod("maxDamageIfAbsent", int.class).invoke(s, 50);
        }), "a durability the mod set stays");
        assertEquals(77, durabilityAfter(owo, s -> owo.getMethod("method_7895", int.class).invoke(s, 77)),
                "the game reaches the override through the bridge javac wrote for method_7895");
    }

    @Test
    @DisplayName("the tab contents read an item's own fillItemCategory and the output's accept by their intermediary ids")
    void contentsReadIntermediaryNames() throws Exception {
        Map<String, byte[]> classes = new HashMap<>();
        classes.put(ITEM, stubClass(ITEM));
        classes.put("test/StackList", stackList());
        classes.put("test/VariantItem", variantItem());
        classes.put("test/EntriesOutput", entriesOutput());
        ClassLoader game = loader(classes);
        Object item = game.loadClass("test.VariantItem").getConstructor().newInstance();
        Object properties = new Object();
        Object tab = "intermediary ingredients tab";

        LegacyCreativeTabContents.tag(properties, tab);
        LegacyCreativeTabContents.claim(item, properties);
        assertEquals(List.of("variant a", "variant b"), List.of(LegacyCreativeTabContents.entries(tab)),
                "the item's own method_7850 chose what the tab shows");

        LegacyCreativeTabContents.vanilla(tab);
        Object output = game.loadClass("test.EntriesOutput").getConstructor().newInstance();
        Method fill = LegacyCreativeTabContents.class.getDeclaredMethod("fill", Object.class, Object.class);
        fill.setAccessible(true);
        fill.invoke(null, tab, output);
        assertEquals(List.of("variant a", "variant b"), output.getClass().getField("accepted").get(output),
                "Fabric API's entries take a stack through method_45420 and an item through method_45421");
        assertEquals(List.of(), output.getClass().getField("prepended").get(output), "prepend is not accept");
    }

    @ParameterizedTest(name = "host {0}")
    @CsvSource({"1.19.4, false, false", "1.20, true, true", "26.3, true, false"})
    @DisplayName("Fabric 1.19.3 and 1.19.4 have no tab registry and are left alone; 26.x keeps Mojang's names")
    void hostGates(String host, boolean registered, boolean intermediary) {
        RetromodVersion.TARGET_MC_VERSION = host;
        new Fabric_1_19_2_to_1_19_3().registerRedirects(transformer);
        assertEquals(registered, LegacyItemCategoryBridge.isRegistered(transformer.getSyntheticClasses()::containsKey));
        assertEquals(intermediary, transformer.isPostProcessEnabled(LegacyItemCategoryBridge.INTERMEDIARY_FLAG));
    }

    private void registerFabric() {
        // Shims register before polyfills, as at pre-launch and in the CLI.
        new Fabric_1_19_2_to_1_19_3().registerRedirects(transformer);
        new FabricApiPolyfill().registerPolyfills(transformer);
    }

    /** {@code new Item(new <settings>().<tab>(ItemGroup.MISC))} in intermediary names, with Fabric's durability calls, and the old category calls. */
    private static byte[] oldItems(String settings, String tabName, String self) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, "test/ModItems", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "make", "()L" + ITEM + ";", null, null);
        mv.visitCode();
        mv.visitTypeInsn(NEW, settings);
        mv.visitInsn(DUP);
        mv.visitMethodInsn(INVOKESPECIAL, settings, "<init>", "()V", false);
        mv.visitFieldInsn(GETSTATIC, TAB, "field_7932", L_TAB);
        mv.visitMethodInsn(INVOKEVIRTUAL, settings, tabName, "(" + L_TAB + ")" + self, false);
        if (settings.equals(SETTINGS)) {
            mv.visitIntInsn(BIPUSH, 64);
            mv.visitMethodInsn(INVOKEVIRTUAL, settings, "maxDamageIfAbsent", "(I)" + self, false);
            mv.visitIntInsn(BIPUSH, 32);
            mv.visitMethodInsn(INVOKEVIRTUAL, settings, "maxDamage", "(I)" + self, false);
        }
        mv.visitVarInsn(ASTORE, 0);
        mv.visitTypeInsn(NEW, ITEM);
        mv.visitInsn(DUP);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitMethodInsn(INVOKESPECIAL, ITEM, "<init>", "(" + L_PROPERTIES + ")V", false);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        MethodVisitor category = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "category", "(L" + ITEM + ";)" + L_TAB, null, null);
        category.visitCode();
        category.visitVarInsn(ALOAD, 0);
        category.visitMethodInsn(INVOKEVIRTUAL, ITEM, "method_7859", "()" + L_TAB, false);
        category.visitInsn(ARETURN);
        category.visitMaxs(0, 0);
        category.visitEnd();
        MethodVisitor allowed = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "allowed", "(L" + ITEM + ";" + L_TAB + ")Z", null, null);
        allowed.visitCode();
        allowed.visitVarInsn(ALOAD, 0);
        allowed.visitVarInsn(ALOAD, 1);
        allowed.visitMethodInsn(INVOKEVIRTUAL, ITEM, "method_7877", "(" + L_TAB + ")Z", false);
        allowed.visitInsn(IRETURN);
        allowed.visitMaxs(0, 0);
        allowed.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** owo-lib's {@code OwoItemSettings} in intermediary names: covariant calls that super-call FabricItemSettings, and the bridges for the game's ids. */
    private static byte[] owoLikeSettings() {
        String name = "test/OwoLike";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, name, null, SETTINGS, null);
        constructor(cw, SETTINGS);
        for (String method : new String[]{"maxDamage", "maxDamageIfAbsent"}) {
            MethodVisitor own = cw.visitMethod(ACC_PUBLIC, method, "(I)L" + name + ";", null, null);
            own.visitCode();
            own.visitVarInsn(ALOAD, 0);
            own.visitVarInsn(ILOAD, 1);
            own.visitMethodInsn(INVOKESPECIAL, SETTINGS, method, "(I)L" + SETTINGS + ";", false);
            own.visitTypeInsn(CHECKCAST, name);
            own.visitInsn(ARETURN);
            own.visitMaxs(0, 0);
            own.visitEnd();
        }
        String[][] bridges = {{"method_7895", "maxDamage"}, {"method_7898", "maxDamageIfAbsent"}};
        for (String[] bridge : bridges) {
            MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_BRIDGE | ACC_SYNTHETIC, bridge[0], "(I)" + L_PROPERTIES, null, null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitVarInsn(ILOAD, 1);
            mv.visitMethodInsn(INVOKEVIRTUAL, name, bridge[1], "(I)L" + name + ";", false);
            mv.visitInsn(ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** The intermediary {@code Item.Properties} that keeps the durability it was last given. */
    private static byte[] recordingProperties() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, PROPERTIES, null, "java/lang/Object", null);
        cw.visitField(ACC_PUBLIC, "durability", "I", null, null).visitEnd();
        constructor(cw, "java/lang/Object");
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, "method_7895", "(I)" + L_PROPERTIES, null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitVarInsn(ILOAD, 1);
        mv.visitFieldInsn(PUTFIELD, PROPERTIES, "durability", "I");
        mv.visitVarInsn(ALOAD, 0);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** One step on a fresh settings object. */
    private interface SettingsStep {
        void run(Object settings) throws Exception;
    }

    /** The durability a fresh {@code type} holds after {@code step}; a StackOverflowError fails the test. */
    private static int durabilityAfter(Class<?> type, SettingsStep step) throws Exception {
        Object settings = type.getConstructor().newInstance();
        try {
            step.run(settings);
        } catch (InvocationTargetException failed) {
            if (failed.getCause() instanceof StackOverflowError) fail("the durability call re-entered the override until the stack overflowed");
            throw failed;
        }
        return (int) type.getField("durability").get(settings);
    }

    /** {@code class StackList extends ArrayList} with a static {@code create()}, standing in for NonNullList. */
    private static byte[] stackList() {
        ClassWriter list = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        list.visit(V17, ACC_PUBLIC | ACC_SUPER, "test/StackList", null, "java/util/ArrayList", null);
        constructor(list, "java/util/ArrayList");
        MethodVisitor create = list.visitMethod(ACC_PUBLIC | ACC_STATIC, "create", "()Ltest/StackList;", null, null);
        create.visitCode();
        create.visitTypeInsn(NEW, "test/StackList");
        create.visitInsn(DUP);
        create.visitMethodInsn(INVOKESPECIAL, "test/StackList", "<init>", "()V", false);
        create.visitInsn(ARETURN);
        create.visitMaxs(0, 0);
        create.visitEnd();
        list.visitEnd();
        return list.toByteArray();
    }

    /** An intermediary item whose own old {@code method_7850} adds two variants. */
    private static byte[] variantItem() {
        ClassWriter item = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        item.visit(V17, ACC_PUBLIC | ACC_SUPER, "test/VariantItem", null, ITEM, null);
        constructor(item, ITEM);
        MethodVisitor fill = item.visitMethod(ACC_PUBLIC, "method_7850", "(Ljava/lang/Object;Ltest/StackList;)V", null, null);
        fill.visitCode();
        for (String variant : new String[]{"variant a", "variant b"}) {
            fill.visitVarInsn(ALOAD, 2);
            fill.visitLdcInsn(variant);
            fill.visitMethodInsn(INVOKEVIRTUAL, "test/StackList", "add", "(Ljava/lang/Object;)Z", false);
            fill.visitInsn(POP);
        }
        fill.visitInsn(RETURN);
        fill.visitMaxs(0, 0);
        fill.visitEnd();
        item.visitEnd();
        return item.toByteArray();
    }

    /** Fabric API's item group entries in intermediary names: {@code method_45421} accepts, {@code prepend} puts first. */
    private static byte[] entriesOutput() {
        String name = "test/EntriesOutput";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, name, null, "java/lang/Object", null);
        for (String field : new String[]{"accepted", "prepended"}) {
            cw.visitField(ACC_PUBLIC | ACC_FINAL, field, "Ljava/util/List;", null, null).visitEnd();
        }
        MethodVisitor init = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        for (String field : new String[]{"accepted", "prepended"}) {
            init.visitVarInsn(ALOAD, 0);
            init.visitTypeInsn(NEW, "java/util/ArrayList");
            init.visitInsn(DUP);
            init.visitMethodInsn(INVOKESPECIAL, "java/util/ArrayList", "<init>", "()V", false);
            init.visitFieldInsn(PUTFIELD, name, field, "Ljava/util/List;");
        }
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        String[][] methods = {{"method_45421", "accepted"}, {"prepend", "prepended"}};
        for (String[] method : methods) {
            MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, method[0], "(Ljava/lang/String;)V", null, null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitFieldInsn(GETFIELD, name, method[1], "Ljava/util/List;");
            mv.visitVarInsn(ALOAD, 1);
            mv.visitMethodInsn(INVOKEINTERFACE, "java/util/List", "add", "(Ljava/lang/Object;)Z", true);
            mv.visitInsn(POP);
            mv.visitInsn(RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static ClassLoader loader(Map<String, byte[]> classes) {
        return new ClassLoader(LegacyItemCategoryBridgeIntermediaryTest.class.getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                synchronized (getClassLoadingLock(name)) {
                    byte[] bytes = classes.get(name.replace('.', '/'));
                    if (bytes == null) return super.loadClass(name, resolve);
                    Class<?> loaded = findLoadedClass(name);
                    return loaded != null ? loaded : defineClass(name, bytes, 0, bytes.length);
                }
            }
        };
    }

    private static byte[] stubClass(String name) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, name, null, "java/lang/Object", null);
        constructor(cw, "java/lang/Object");
        cw.visitEnd();
        return cw.toByteArray();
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

    private static ClassNode read(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst()
                .orElseThrow(() -> new AssertionError("no " + name + " in " + node.name));
    }

    private static MethodNode method(ClassNode node, String name, String desc) {
        return node.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(desc)).findFirst()
                .orElseThrow(() -> new AssertionError("no " + name + desc + " in " + node.name));
    }

    private static List<String> calls(MethodNode method) {
        List<String> calls = new ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call) calls.add(call.owner + "." + call.name);
        }
        return calls;
    }

    private static FieldInsnNode firstField(MethodNode method) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof FieldInsnNode field) return field;
        }
        throw new AssertionError("no field read in " + method.name);
    }

    private static void verify(ClassNode node) throws Exception {
        for (MethodNode method : node.methods) new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
    }
}
