/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.polyfill.fabric.FabricApiPolyfill;
import com.retromod.shim.fabric.Fabric_1_19_2_to_1_19_3;
import com.retromod.shim.forge.CreativeModeTabBridge;
import com.retromod.shim.forge.Forge_1_19_2_to_1_19_3;
import com.retromod.shim.forge.embedded.LegacyCreativeTabContents;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** A 1.16 to 1.19.2 mod's creative tab tags, vanilla tab constants and item category calls on 1.20 and newer hosts. */
@Timeout(60)
class LegacyItemCategoryBridgeTest {

    private static final String TAB = "net/minecraft/world/item/CreativeModeTab";
    private static final String L_TAB = "L" + TAB + ";";
    private static final String ITEM = "net/minecraft/world/item/Item";
    private static final String PROPERTIES = "net/minecraft/world/item/Item$Properties";
    private static final String L_PROPERTIES = "L" + PROPERTIES + ";";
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

    @Test
    @DisplayName("on Fabric 26.3 an old item's tab, vanilla tab constant and category call reach the bridge, and the item is claimed")
    void fabricOldTabCallsTakeTheBridge() throws Exception {
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        registerFabric();

        ClassNode out = read(transformer.transformClass(oldItems(PROPERTIES, "tab", L_PROPERTIES), "test/ModItems"));
        assertEquals(List.of(PROPERTIES + ".<init>", CALLS + ".TAB_MISC", CALLS + ".tab", ITEM + ".<init>", CONTENTS + ".claim"),
                calls(method(out, "make")), "1.19.3 removed tab(...) and TAB_MISC, and the item has to join the tab it named");
        assertEquals(List.of(CALLS + ".getItemCategory"), calls(method(out, "category")));
        assertEquals(List.of(CALLS + ".allowedIn"), calls(method(out, "allowed")), "Mojang spelled it allowdedIn until 1.19");
        verify(out);
    }

    @Test
    @DisplayName("on Fabric 26.3 FabricItemSettings' group, maxDamage and maxDamageIfAbsent take the bridge")
    void fabricItemSettingsTakeTheBridge() throws Exception {
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        registerFabric();

        ClassNode out = read(transformer.transformClass(oldItems(SETTINGS, "group", "L" + SETTINGS + ";"), "test/ModItems"));
        List<String> calls = calls(method(out, "make"));
        assertTrue(calls.contains(CALLS + ".tab"), "Fabric API for 26.3 has no FabricItemSettings.group: " + calls);
        assertTrue(calls.contains(CALLS + ".maxDamageIfAbsent"), calls.toString());
        assertTrue(calls.contains(CALLS + ".durability"), "maxDamage records the durability that maxDamageIfAbsent keeps: " + calls);
        assertTrue(calls.contains(CONTENTS + ".claim"), calls.toString());
        verify(out);
    }

    @Test
    @DisplayName("on Forge the vanilla constants and category calls take the bridge, and tab(...) keeps Forge's own bridge")
    void forgeKeepsItsOwnTabCall() throws Exception {
        RetromodVersion.TARGET_MC_VERSION = "26.2";
        new Forge_1_19_2_to_1_19_3().registerRedirects(transformer);

        ClassNode out = read(transformer.transformClass(oldItems(PROPERTIES, "tab", L_PROPERTIES), "test/ModItems"));
        List<String> calls = calls(method(out, "make"));
        assertTrue(calls.contains(CALLS + ".TAB_MISC"), calls.toString());
        assertTrue(calls.contains("com/retromod/generated/LegacyCreativeModeTab.tab"), "Forge's tab bridge still tags the properties: " + calls);
        assertFalse(calls.contains(CALLS + ".tab"), calls.toString());
        verify(out);
    }

    @Test
    @DisplayName("a 1.19.4 host, whose tabs are not registry entries yet, is left as it was")
    void hostBefore1_20IsLeftAlone() {
        RetromodVersion.TARGET_MC_VERSION = "1.19.4";
        LegacyItemCategoryBridge.register(transformer, true);
        assertFalse(transformer.getSyntheticClasses().containsKey(CALLS));
    }

    @ParameterizedTest(name = "host {0}")
    @ValueSource(strings = {"1.20.1", "1.21.1", "1.21.4", "1.21.11", "26.3"})
    @DisplayName("the generated calls look a tab up by its id in each host's names and verify")
    void generatedCallsFollowTheHost(String host) throws Exception {
        ClassNode calls = read(LegacyItemCategoryBridge.generateCalls(host));
        verify(calls);
        MethodNode lookup = method(calls, "lookup");
        boolean renamed = RetromodVersion.compareMcVersions(host, "1.21.11") >= 0;
        String id = renamed ? "net/minecraft/resources/Identifier" : "net/minecraft/resources/ResourceLocation";
        String get = RetromodVersion.compareMcVersions(host, "1.21.2") >= 0 ? "getValue" : "get";
        assertTrue(calls(lookup).contains("net/minecraft/core/Registry." + get), calls(lookup).toString());
        assertTrue(calls(lookup).stream().anyMatch(call -> call.startsWith(id + ".")), "the id class of " + host + ": " + calls(lookup));
        assertEquals("ingredients", ldc(method(calls, "TAB_MISC")), "1.19.3 moved the old miscellaneous items to ingredients");
        assertEquals("tools_and_utilities", ldc(method(calls, "TAB_TOOLS")));
        assertFalse(calls(method(calls, "TAB_SEARCH")).contains(CONTENTS + ".vanilla"),
                "the game builds the search tab itself, so nothing is added to it");
    }

    @Test
    @DisplayName("an old fillItemCategory call on a vanilla class goes to the helpers, and a mod's own stays")
    void fillItemCategoryCallsGoToTheHelpers() {
        String desc = "(" + L_TAB + "Lnet/minecraft/core/NonNullList;)V";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, "test/RubyItem", null, ITEM, null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, "fillItemCategory", desc, null, null);
        mv.visitCode();
        for (String[] call : new String[][]{{"" + INVOKESPECIAL, ITEM}, {"" + INVOKEVIRTUAL, ITEM}, {"" + INVOKEVIRTUAL, "test/RubyItem"}}) {
            mv.visitVarInsn(ALOAD, 0);
            mv.visitVarInsn(ALOAD, 1);
            mv.visitVarInsn(ALOAD, 2);
            mv.visitMethodInsn(Integer.parseInt(call[0]), call[1], "fillItemCategory", desc, false);
        }
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();

        List<String> calls = calls(method(read(LegacyItemCategoryBridge.apply(cw.toByteArray())), "fillItemCategory"));
        assertEquals(List.of(CALLS + ".fillItemCategory", CALLS + ".fillItemCategoryVirtual", "test/RubyItem.fillItemCategory"), calls,
                "a super call takes the old default, or the helper would run this override again");
    }

    @Test
    @DisplayName("a super call through a mod's own base that never declares fillItemCategory goes to the helper, and one whose base does stays")
    void fillItemCategoryThroughAModBase() {
        String desc = "(" + L_TAB + "Lnet/minecraft/core/NonNullList;)V";
        Map<String, byte[]> jar = new HashMap<>();
        // Supplementaries' AbstractMobContainerItem extends BlockItem and has no fillItemCategory of its own.
        jar.put("test/AbstractMobContainerItem", subclassWith("test/AbstractMobContainerItem", "net/minecraft/world/item/BlockItem", null));
        jar.put("test/JarItem", subclassWith("test/JarItem", "test/AbstractMobContainerItem", "test/AbstractMobContainerItem"));
        jar.put("test/OwnBase", subclassWith("test/OwnBase", ITEM, ITEM));
        jar.put("test/Child", subclassWith("test/Child", "test/OwnBase", "test/OwnBase"));
        try (var scope = transformer.pushJarClassBytesProvider(jar::get)) {
            assertEquals(List.of(CALLS + ".fillItemCategory"),
                    calls(method(read(LegacyItemCategoryBridge.apply(jar.get("test/JarItem"))), "fillItemCategory", desc)),
                    "the jar's filled variants were lost to NoSuchMethodError when its override ran");
            assertEquals(List.of("test/OwnBase.fillItemCategory"),
                    calls(method(read(LegacyItemCategoryBridge.apply(jar.get("test/Child"))), "fillItemCategory", desc)),
                    "the mod's own base declares the method, so the super call runs it");
        }
    }

    @Test
    @DisplayName("maxDamageIfAbsent sets a durability only while the max damage is 0, as Fabric API and the game's defaultDurability did")
    void maxDamageIfAbsentFollowsTheMaxDamage() throws Exception {
        Map<String, byte[]> classes = new HashMap<>();
        classes.put(PROPERTIES, recordingProperties());
        classes.put(CALLS, LegacyItemCategoryBridge.generateCalls("26.3"));
        // The types the other generated methods name, which reflection resolves.
        for (String type : new String[]{TAB, ITEM, "net/minecraft/core/NonNullList"}) classes.put(type, stubClass(type));
        ClassLoader loader = loader(classes);
        Class<?> calls = loader.loadClass(CALLS.replace('/', '.'));
        Class<?> properties = loader.loadClass(PROPERTIES.replace('/', '.'));
        Method durability = calls.getMethod("durability", properties, int.class);
        Method ifAbsent = calls.getMethod("maxDamageIfAbsent", properties, int.class);

        Object fresh = properties.getConstructor().newInstance();
        ifAbsent.invoke(null, fresh, 50);
        assertEquals(50, properties.getField("durability").get(fresh));
        Object set = properties.getConstructor().newInstance();
        durability.invoke(null, set, 100);
        ifAbsent.invoke(null, set, 50);
        assertEquals(100, properties.getField("durability").get(set), "a durability the mod set stays");
        Object zero = properties.getConstructor().newInstance();
        durability.invoke(null, zero, 0);
        ifAbsent.invoke(null, zero, 7);
        assertEquals(7, properties.getField("durability").get(zero), "a max damage of 0 is no durability");
    }

    @Test
    @DisplayName("from 1.20.5 the game's own durability calls are recorded and defaultDurability takes the same rule; 1.20.1 keeps both")
    void durabilityCallsFollowTheHost() throws Exception {
        String self = "(I)" + L_PROPERTIES;
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, "test/Tools", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "make", "(" + L_PROPERTIES + ")" + L_PROPERTIES, null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitIntInsn(BIPUSH, 64);
        mv.visitMethodInsn(INVOKEVIRTUAL, PROPERTIES, "durability", self, false);
        mv.visitIntInsn(BIPUSH, 32);
        mv.visitMethodInsn(INVOKEVIRTUAL, PROPERTIES, "defaultDurability", self, false);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();

        RetromodVersion.TARGET_MC_VERSION = "26.2";
        new Forge_1_19_2_to_1_19_3().registerRedirects(transformer);
        ClassNode out = read(transformer.transformClass(cw.toByteArray(), "test/Tools"));
        assertEquals(List.of(CALLS + ".durability", CALLS + ".maxDamageIfAbsent"), calls(method(out, "make")),
                "1.20.5 removed defaultDurability, and its rule needs the durability the mod set");
        verify(out);

        transformer.clearRedirectsForTesting();
        RetromodVersion.TARGET_MC_VERSION = "1.20.1";
        new Forge_1_19_2_to_1_19_3().registerRedirects(transformer);
        assertEquals(List.of(PROPERTIES + ".durability", PROPERTIES + ".defaultDurability"),
                calls(method(read(transformer.transformClass(cw.toByteArray(), "test/Tools")), "make")),
                "1.20.1 still has defaultDurability");
    }

    @Test
    @DisplayName("on Fabric 26.3 a settings subclass whose durability bridge calls its own maxDamage sets the durability once, as owo-lib's does")
    void settingsSubclassSuperCallsStayNonVirtual() throws Exception {
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        registerFabric();
        byte[] settings = transformer.transformClass(owoLikeSettings(), "test/OwoLike");
        byte[] user = transformer.transformClass(settingsUser(SETTINGS, "maxDamage", "maxDamageIfAbsent"), "test/SettingsUser");

        ClassNode out = read(settings);
        String self = "(I)Ltest/OwoLike;";
        assertEquals(List.of(CALLS + ".recordDurability", PROPERTIES + ".durability"), calls(method(out, "maxDamage", self)),
                "the super call records the durability and stays a super call: the helper's virtual call would run the override again");
        assertEquals(List.of(CALLS + ".durabilityIfAbsent", PROPERTIES + ".durability"), calls(method(out, "maxDamageIfAbsent", self)));
        assertEquals(INVOKESPECIAL, lastCall(method(out, "maxDamage", self)).getOpcode());
        assertSame(settings, LegacyItemCategoryBridge.apply(settings), "a second pass adds no second record");
        verify(out);

        ClassLoader loader = loader(durabilityClasses(Map.of("test/OwoLike", settings, "test/SettingsUser", user)));
        Class<?> owo = loader.loadClass("test.OwoLike");
        Class<?> users = loader.loadClass("test.SettingsUser");
        assertEquals(250, durabilityAfter(owo, s -> owo.getMethod("maxDamage", int.class).invoke(s, 250)));
        assertEquals(50, durabilityAfter(owo, s -> owo.getMethod("maxDamageIfAbsent", int.class).invoke(s, 50)));
        assertEquals(100, durabilityAfter(owo, s -> {
            owo.getMethod("maxDamage", int.class).invoke(s, 100);
            owo.getMethod("maxDamageIfAbsent", int.class).invoke(s, 50);
        }), "a durability the mod set stays");
        // The game and other mods reach the override through the remapped bridges, and old calls through the helpers.
        assertEquals(77, durabilityAfter(owo, s -> owo.getMethod("durability", int.class).invoke(s, 77)));
        assertEquals(300, durabilityAfter(owo, s -> users.getMethod("set", owo.getSuperclass(), int.class).invoke(null, s, 300)));
        assertEquals(120, durabilityAfter(owo, s -> {
            users.getMethod("set", owo.getSuperclass(), int.class).invoke(null, s, 120);
            users.getMethod("setIfAbsent", owo.getSuperclass(), int.class).invoke(null, s, 40);
        }));
    }

    @Test
    @DisplayName("on Forge 26.2 an Item.Properties subclass's super durability calls stay super calls and keep the old defaultDurability rule")
    void propertiesSubclassSuperCallsStayNonVirtual() throws Exception {
        RetromodVersion.TARGET_MC_VERSION = "26.2";
        new Forge_1_19_2_to_1_19_3().registerRedirects(transformer);
        byte[] properties = transformer.transformClass(overridingProperties(), "test/ToolProperties");
        byte[] user = transformer.transformClass(settingsUser(PROPERTIES, "durability", "defaultDurability"), "test/SettingsUser");

        ClassNode out = read(properties);
        assertEquals(List.of(CALLS + ".recordDurability", PROPERTIES + ".durability"), calls(method(out, "durability")));
        assertEquals(List.of(CALLS + ".durabilityIfAbsent", PROPERTIES + ".durability"), calls(method(out, "defaultDurability")),
                "26.2 has no defaultDurability, so its super call sets a durability only while none is recorded");
        assertEquals(List.of(CALLS + ".durability"), calls(method(read(user), "set")));
        verify(out);

        ClassLoader loader = loader(durabilityClasses(Map.of("test/ToolProperties", properties, "test/SettingsUser", user)));
        Class<?> tool = loader.loadClass("test.ToolProperties");
        Class<?> users = loader.loadClass("test.SettingsUser");
        Class<?> base = tool.getSuperclass();
        assertEquals(64, durabilityAfter(tool, p -> users.getMethod("set", base, int.class).invoke(null, p, 64)));
        assertEquals(64, durabilityAfter(tool, p -> {
            users.getMethod("set", base, int.class).invoke(null, p, 64);
            tool.getMethod("defaultDurability", int.class).invoke(p, 32);
        }), "the recorded durability stays");
        assertEquals(32, durabilityAfter(tool, p -> tool.getMethod("defaultDurability", int.class).invoke(p, 32)));
    }

    /** One step on a fresh settings object, which fails the test on a StackOverflowError instead of passing it on. */
    private interface SettingsStep {
        void run(Object settings) throws Exception;
    }

    /** The durability a fresh {@code type} holds after {@code step}. */
    private static int durabilityAfter(Class<?> type, SettingsStep step) throws Exception {
        Object settings = type.getConstructor().newInstance();
        try {
            step.run(settings);
        } catch (java.lang.reflect.InvocationTargetException failed) {
            if (failed.getCause() instanceof StackOverflowError) fail("the durability call re-entered the override until the stack overflowed");
            throw failed;
        }
        return (int) type.getField("durability").get(settings);
    }

    /** The stand-in game classes, the calls for 26.3 and {@code mod}'s classes, for a run in a JVM. */
    private static Map<String, byte[]> durabilityClasses(Map<String, byte[]> mod) {
        Map<String, byte[]> classes = new HashMap<>(mod);
        classes.put(PROPERTIES, recordingProperties());
        classes.put(CALLS, LegacyItemCategoryBridge.generateCalls("26.3"));
        // The types the other generated methods name, which loading resolves.
        for (String type : new String[]{TAB, ITEM, "net/minecraft/core/NonNullList"}) classes.put(type, stubClass(type));
        return classes;
    }

    /**
     * owo-lib's {@code OwoItemSettings} as the remap leaves it: covariant {@code maxDamage} and {@code maxDamageIfAbsent} that
     * super-call FabricItemSettings, and the bridges javac wrote for the game's methods, now named {@code durability} and
     * {@code defaultDurability}, which call them back.
     */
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
        String[][] bridges = {{"maxDamage", "L" + SETTINGS + ";", "maxDamage"}, {"durability", L_PROPERTIES, "maxDamage"},
                {"maxDamageIfAbsent", "L" + SETTINGS + ";", "maxDamageIfAbsent"}, {"defaultDurability", L_PROPERTIES, "maxDamageIfAbsent"}};
        for (String[] bridge : bridges) {
            MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_BRIDGE | ACC_SYNTHETIC, bridge[0], "(I)" + bridge[1], null, null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitVarInsn(ILOAD, 1);
            mv.visitMethodInsn(INVOKEVIRTUAL, name, bridge[2], "(I)L" + name + ";", false);
            mv.visitInsn(ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** An {@code Item.Properties} subclass whose {@code durability} and old {@code defaultDurability} super-call the game's. */
    private static byte[] overridingProperties() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, "test/ToolProperties", null, PROPERTIES, null);
        constructor(cw, PROPERTIES);
        for (String method : new String[]{"durability", "defaultDurability"}) {
            MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, method, "(I)" + L_PROPERTIES, null, null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitVarInsn(ILOAD, 1);
            mv.visitMethodInsn(INVOKESPECIAL, PROPERTIES, method, "(I)" + L_PROPERTIES, false);
            mv.visitInsn(ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** {@code static set(owner s, int n)} and {@code setIfAbsent(owner s, int n)}: plain calls of the two methods on {@code owner}. */
    private static byte[] settingsUser(String owner, String set, String setIfAbsent) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, "test/SettingsUser", null, "java/lang/Object", null);
        String[][] methods = {{"set", set}, {"setIfAbsent", setIfAbsent}};
        for (String[] method : methods) {
            MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, method[0], "(L" + owner + ";I)V", null, null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitVarInsn(ILOAD, 1);
            mv.visitMethodInsn(INVOKEVIRTUAL, owner, method[1], "(I)L" + owner + ";", false);
            mv.visitInsn(POP);
            mv.visitInsn(RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static MethodInsnNode lastCall(MethodNode method) {
        MethodInsnNode last = null;
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call) last = call;
        }
        return last;
    }

    /** {@code class name extends superName}, whose fillItemCategory super-calls {@code superOwner}'s, or with none when null. */
    private static byte[] subclassWith(String name, String superName, String superOwner) {
        String desc = "(" + L_TAB + "Lnet/minecraft/core/NonNullList;)V";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, name, null, superName, null);
        if (superOwner != null) {
            MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, "fillItemCategory", desc, null, null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitVarInsn(ALOAD, 1);
            mv.visitVarInsn(ALOAD, 2);
            mv.visitMethodInsn(INVOKESPECIAL, superOwner, "fillItemCategory", desc, false);
            mv.visitInsn(RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** {@code Item.Properties} that keeps the durability it was last given. */
    private static byte[] recordingProperties() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, PROPERTIES, null, "java/lang/Object", null);
        cw.visitField(ACC_PUBLIC, "durability", "I", null, null).visitEnd();
        constructor(cw, "java/lang/Object");
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, "durability", "(I)" + L_PROPERTIES, null, null);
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

    @Test
    @DisplayName("an item tagged with a vanilla tab has that category, is allowed in it and search, and its own variants are listed")
    void taggedItemsAnswerTheirCategory() throws Exception {
        ClassLoader game = gameClasses();
        Object item = game.loadClass("test.VariantItem").getConstructor().newInstance();
        Object properties = new Object();
        Object tab = "ingredients tab";
        Object search = "search tab";

        LegacyCreativeTabContents.tag(properties, tab);
        LegacyCreativeTabContents.claim(item, properties);

        assertSame(tab, LegacyCreativeTabContents.categoryOf(item));
        assertTrue(LegacyCreativeTabContents.allowedIn(item, tab, search));
        assertTrue(LegacyCreativeTabContents.allowedIn(item, search, search), "an item with a tab was in search too");
        assertFalse(LegacyCreativeTabContents.allowedIn(item, "combat tab", search));
        assertEquals(List.of("variant a", "variant b"), List.of(LegacyCreativeTabContents.entries(tab)),
                "the item's own old fillItemCategory chose what the tab showed");

        // The vanilla tab hands its entries to the output the game fills it through.
        LegacyCreativeTabContents.vanilla(tab);
        List<Object> accepted = new ArrayList<>();
        Object output = new Output(accepted);
        Method fill = LegacyCreativeTabContents.class.getDeclaredMethod("fill", Object.class, Object.class);
        fill.setAccessible(true);
        fill.invoke(null, tab, output);
        assertEquals(List.of("variant a", "variant b"), accepted);
        fill.invoke(null, "a tab no old constant named", output);
        assertEquals(2, accepted.size(), "only vanilla tabs an old mod named get its items");
    }

    @Test
    @DisplayName("the old item group builder links as mods call it: create(Identifier), both appendItems forms, build() as a tab")
    void itemGroupBuilderMatchesOldCalls() throws Exception {
        ClassNode shim = new ClassNode();
        try (var in = getClass().getClassLoader().getResourceAsStream(
                "com/retromod/shim/api/fabric/embedded/FabricItemGroupBuilderShim.class")) {
            new ClassReader(in.readAllBytes()).accept(shim, 0);
        }
        String self = "Lcom/retromod/shim/api/fabric/embedded/FabricItemGroupBuilderShim;";
        method(shim, "create", "(Lnet/minecraft/class_2960;)" + self);
        method(shim, "appendItems", "(Ljava/util/function/Consumer;)" + self);
        method(shim, "appendItems", "(Ljava/util/function/BiConsumer;)" + self);
        method(shim, "build", "()Lnet/minecraft/class_1761;");
        method(shim, "build", "(Lnet/minecraft/class_2960;Ljava/util/function/Supplier;)Lnet/minecraft/class_1761;");
    }

    @Test
    @DisplayName("Forge's generated tab contents skip a repeated stack and a stack of 16, which the game refuses, and list the rest")
    void forgeTabContentsSkipRefusedStacks() throws Exception {
        String stack = "net/minecraft/world/item/ItemStack";
        String itemLike = "net/minecraft/world/level/ItemLike";
        String output = TAB + "$Output";
        Map<String, byte[]> classes = new HashMap<>();
        String generator = TAB + "$DisplayItemsGenerator";
        classes.put(generator, stubInterface(generator, "accept", "(L" + TAB + "$ItemDisplayParameters;L" + output + ";)V"));
        classes.put(TAB + "$ItemDisplayParameters", stubClass(TAB + "$ItemDisplayParameters"));
        classes.put(itemLike, stubInterface(itemLike, null, null));
        classes.put(output, outputInterface(output, stack, itemLike));
        classes.put(stack, stackClass(stack));
        classes.put(ITEM, stubClass(ITEM, itemLike));
        classes.put("test/StackList", stackListClass());
        classes.put("test/JarItem", variantItem(stack));
        classes.put("test/RefusingOutput", refusingOutput(output, stack, itemLike));
        Method generate = CreativeModeTabBridge.class.getDeclaredMethod("generateContents");
        generate.setAccessible(true);
        classes.put(CreativeModeTabBridge.CONTENTS, (byte[]) generate.invoke(null));
        ClassLoader loader = loader(classes);

        // An old jar item whose own fillItemCategory adds a stack twice and a stack of 16 between two good ones.
        Object item = loader.loadClass("test.JarItem").getConstructor().newInstance();
        Object properties = new Object();
        Object tab = "an old mod's own tab";
        LegacyCreativeTabContents.tag(properties, tab);
        LegacyCreativeTabContents.claim(item, properties);
        // Loading the class runs the verifier over every method and its stack map frames.
        Class<?> contentsType = Class.forName(CreativeModeTabBridge.CONTENTS.replace('/', '.'), true, loader);
        Object contents = contentsType.getConstructor().newInstance();
        contentsType.getField("tab").set(contents, tab);
        Object refusing = loader.loadClass("test.RefusingOutput").getConstructor().newInstance();

        contentsType.getMethod("accept", loader.loadClass((TAB + "$ItemDisplayParameters").replace('/', '.')),
                loader.loadClass(output.replace('/', '.'))).invoke(contents, null, refusing);

        List<?> accepted = (List<?>) refusing.getClass().getField("accepted").get(refusing);
        assertEquals(2, accepted.size(), "the first stack and the last one are listed, and the refused two are skipped: " + accepted);
    }

    /** What a vanilla tab's output receives. */
    public static final class Output {
        private final List<Object> accepted;

        Output(List<Object> accepted) {
            this.accepted = accepted;
        }

        public void accept(String entry) {
            accepted.add(entry);
        }
    }

    private void registerFabric() {
        // Shims register before polyfills, as at pre-launch and in the CLI.
        new Fabric_1_19_2_to_1_19_3().registerRedirects(transformer);
        new FabricApiPolyfill().registerPolyfills(transformer);
    }

    /** {@code new Item(new <settings>().<tab>(CreativeModeTab.TAB_MISC))}, with Fabric's durability calls, and the old category calls. */
    private static byte[] oldItems(String settings, String tabName, String self) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, "test/ModItems", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "make", "()L" + ITEM + ";", null, null);
        mv.visitCode();
        mv.visitTypeInsn(NEW, settings);
        mv.visitInsn(DUP);
        mv.visitMethodInsn(INVOKESPECIAL, settings, "<init>", "()V", false);
        mv.visitFieldInsn(GETSTATIC, TAB, "TAB_MISC", L_TAB);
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
        category.visitMethodInsn(INVOKEVIRTUAL, ITEM, "getItemCategory", "()" + L_TAB, false);
        category.visitInsn(ARETURN);
        category.visitMaxs(0, 0);
        category.visitEnd();
        // 1.16's spelling of allowedIn, which an old item's own code calls.
        MethodVisitor allowed = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "allowed", "(L" + ITEM + ";" + L_TAB + ")Z", null, null);
        allowed.visitCode();
        allowed.visitVarInsn(ALOAD, 0);
        allowed.visitVarInsn(ALOAD, 1);
        allowed.visitMethodInsn(INVOKEVIRTUAL, ITEM, "allowdedIn", "(" + L_TAB + ")Z", false);
        allowed.visitInsn(IRETURN);
        allowed.visitMaxs(0, 0);
        allowed.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** A stand-in {@code Item}, and an item whose own old {@code fillItemCategory} adds two variants to a NonNullList-like list. */
    private static ClassLoader gameClasses() {
        Map<String, byte[]> classes = new HashMap<>();
        classes.put(ITEM, stubClass(ITEM));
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
        classes.put("test/StackList", list.toByteArray());

        ClassWriter item = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        item.visit(V17, ACC_PUBLIC | ACC_SUPER, "test/VariantItem", null, ITEM, null);
        constructor(item, ITEM);
        MethodVisitor fill = item.visitMethod(ACC_PUBLIC, "fillItemCategory", "(Ljava/lang/Object;Ltest/StackList;)V", null, null);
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
        classes.put("test/VariantItem", item.toByteArray());
        return loader(classes);
    }

    private static ClassLoader loader(Map<String, byte[]> classes) {
        return new ClassLoader(LegacyItemCategoryBridgeTest.class.getClassLoader()) {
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

    /** {@code interface Output { void accept(ItemStack); void accept(ItemLike); }} */
    private static byte[] outputInterface(String name, String stack, String itemLike) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(V17, ACC_PUBLIC | ACC_INTERFACE | ACC_ABSTRACT, name, null, "java/lang/Object", null);
        cw.visitMethod(ACC_PUBLIC | ACC_ABSTRACT, "accept", "(L" + stack + ";)V", null, null).visitEnd();
        cw.visitMethod(ACC_PUBLIC | ACC_ABSTRACT, "accept", "(L" + itemLike + ";)V", null, null).visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** {@code class ItemStack { public final int count; ItemStack(int count) }} */
    private static byte[] stackClass(String name) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, name, null, "java/lang/Object", null);
        cw.visitField(ACC_PUBLIC | ACC_FINAL, "count", "I", null, null).visitEnd();
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, "<init>", "(I)V", null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitVarInsn(ILOAD, 1);
        mv.visitFieldInsn(PUTFIELD, name, "count", "I");
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] stackListClass() {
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

    /** An old item whose own fillItemCategory adds stack a, a again, a stack of 16 and stack b. */
    private static byte[] variantItem(String stack) {
        ClassWriter item = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        item.visit(V17, ACC_PUBLIC | ACC_SUPER, "test/JarItem", null, ITEM, null);
        constructor(item, ITEM);
        MethodVisitor fill = item.visitMethod(ACC_PUBLIC, "fillItemCategory", "(Ljava/lang/Object;Ltest/StackList;)V", null, null);
        fill.visitCode();
        fill.visitTypeInsn(NEW, stack);
        fill.visitInsn(DUP);
        fill.visitInsn(ICONST_1);
        fill.visitMethodInsn(INVOKESPECIAL, stack, "<init>", "(I)V", false);
        fill.visitVarInsn(ASTORE, 3);
        for (int count : new int[]{-1, -1, 16, 1}) {
            fill.visitVarInsn(ALOAD, 2);
            if (count < 0) {
                fill.visitVarInsn(ALOAD, 3);
            } else {
                fill.visitTypeInsn(NEW, stack);
                fill.visitInsn(DUP);
                fill.visitIntInsn(BIPUSH, count);
                fill.visitMethodInsn(INVOKESPECIAL, stack, "<init>", "(I)V", false);
            }
            fill.visitMethodInsn(INVOKEVIRTUAL, "test/StackList", "add", "(Ljava/lang/Object;)Z", false);
            fill.visitInsn(POP);
        }
        fill.visitInsn(RETURN);
        fill.visitMaxs(0, 0);
        fill.visitEnd();
        item.visitEnd();
        return item.toByteArray();
    }

    /** An output that refuses what 26.3's tab builder refuses: a stack of other than one, and one it already has. */
    private static byte[] refusingOutput(String output, String stack, String itemLike) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES) {
            @Override
            protected String getCommonSuperClass(String first, String second) {
                return "java/lang/Object";
            }
        };
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, "test/RefusingOutput", null, "java/lang/Object", new String[]{output});
        cw.visitField(ACC_PUBLIC | ACC_FINAL, "accepted", "Ljava/util/List;", null, null).visitEnd();
        MethodVisitor init = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(ALOAD, 0);
        init.visitTypeInsn(NEW, "java/util/ArrayList");
        init.visitInsn(DUP);
        init.visitMethodInsn(INVOKESPECIAL, "java/util/ArrayList", "<init>", "()V", false);
        init.visitFieldInsn(PUTFIELD, "test/RefusingOutput", "accepted", "Ljava/util/List;");
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, "accept", "(L" + stack + ";)V", null, null);
        mv.visitCode();
        org.objectweb.asm.Label one = new org.objectweb.asm.Label();
        org.objectweb.asm.Label fresh = new org.objectweb.asm.Label();
        mv.visitVarInsn(ALOAD, 1);
        mv.visitFieldInsn(GETFIELD, stack, "count", "I");
        mv.visitInsn(ICONST_1);
        mv.visitJumpInsn(IF_ICMPEQ, one);
        mv.visitTypeInsn(NEW, "java/lang/IllegalArgumentException");
        mv.visitInsn(DUP);
        mv.visitLdcInsn("Stack size must be exactly 1");
        mv.visitMethodInsn(INVOKESPECIAL, "java/lang/IllegalArgumentException", "<init>", "(Ljava/lang/String;)V", false);
        mv.visitInsn(ATHROW);
        mv.visitLabel(one);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitFieldInsn(GETFIELD, "test/RefusingOutput", "accepted", "Ljava/util/List;");
        mv.visitVarInsn(ALOAD, 1);
        mv.visitMethodInsn(INVOKEINTERFACE, "java/util/List", "contains", "(Ljava/lang/Object;)Z", true);
        mv.visitJumpInsn(IFEQ, fresh);
        mv.visitTypeInsn(NEW, "java/lang/IllegalStateException");
        mv.visitInsn(DUP);
        mv.visitLdcInsn("Accidentally adding the same item stack twice");
        mv.visitMethodInsn(INVOKESPECIAL, "java/lang/IllegalStateException", "<init>", "(Ljava/lang/String;)V", false);
        mv.visitInsn(ATHROW);
        mv.visitLabel(fresh);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitFieldInsn(GETFIELD, "test/RefusingOutput", "accepted", "Ljava/util/List;");
        mv.visitVarInsn(ALOAD, 1);
        mv.visitMethodInsn(INVOKEINTERFACE, "java/util/List", "add", "(Ljava/lang/Object;)Z", true);
        mv.visitInsn(POP);
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();

        MethodVisitor items = cw.visitMethod(ACC_PUBLIC, "accept", "(L" + itemLike + ";)V", null, null);
        items.visitCode();
        items.visitVarInsn(ALOAD, 0);
        items.visitFieldInsn(GETFIELD, "test/RefusingOutput", "accepted", "Ljava/util/List;");
        items.visitVarInsn(ALOAD, 1);
        items.visitMethodInsn(INVOKEINTERFACE, "java/util/List", "add", "(Ljava/lang/Object;)Z", true);
        items.visitInsn(POP);
        items.visitInsn(RETURN);
        items.visitMaxs(0, 0);
        items.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] stubClass(String name, String... interfaces) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, name, null, "java/lang/Object", interfaces);
        constructor(cw, "java/lang/Object");
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] stubInterface(String name, String method, String desc) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(V17, ACC_PUBLIC | ACC_INTERFACE | ACC_ABSTRACT, name, null, "java/lang/Object", null);
        if (method != null) cw.visitMethod(ACC_PUBLIC | ACC_ABSTRACT, method, desc, null, null).visitEnd();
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

    private static Object ldc(MethodNode method) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof LdcInsnNode ldc) return ldc.cst;
        }
        return null;
    }

    private static void verify(ClassNode node) throws Exception {
        for (MethodNode method : node.methods) new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
    }
}
