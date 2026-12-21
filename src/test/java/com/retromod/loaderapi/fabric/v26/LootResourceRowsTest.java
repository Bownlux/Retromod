/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.loaderapi.LoaderApiContext;
import com.retromod.loaderapi.LoaderApiRuntime;
import com.retromod.shim.fabric.FabricLegacyRegistrationApiShim;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Old loot table events, loot builders, resource conditions and reload listeners reach their 26.x homes through batches L1 and L2. */
class LootResourceRowsTest {

    private static final String API = "net/fabricmc/fabric/api/";
    private static final String MOD_CLASS = "test/loot/Caller";
    private static final String SHARED = "com/retromod/loaderapi/fabric/v26/loot/shared/";
    private static final String LOOT = "net/minecraft/world/level/storage/loot/";
    private static final String OBJECT = "Ljava/lang/Object;";
    private static final String EVENT = "Lnet/fabricmc/fabric/api/event/Event;";
    private static final String BUILDER = "L" + LOOT + "LootTable$Builder;";
    private static final String OLD_SOURCE = "L" + API + "loot/v2/LootTableSource;";
    private static final String MANAGER = "Lnet/minecraft/world/level/storage/loot/LootDataManager;";
    private static final String RESOURCES = "Lnet/minecraft/server/packs/resources/ResourceManager;";
    private static final String ID = "Lnet/minecraft/resources/Identifier;";
    private static final String KEY = "Lnet/minecraft/resources/ResourceKey;";
    // A condition's test from 1.21.2 to 26.3, and from 26.4.
    private static final String TEST_UNTIL_26_3 = "(Lnet/minecraft/resources/RegistryOps$RegistryInfoLookup;)Z";
    private static final String TEST_FROM_26_4 = "(Lnet/minecraft/core/HolderGetter$Provider;)Z";

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @BeforeEach
    void reset() {
        transformer.clearRedirectsForTesting();
    }

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        transformer.setModSourceVersion(null);
        transformer.clearRedirectsForTesting();
    }

    @ParameterizedTest(name = "on {0}")
    @ValueSource(strings = {"26.1", "26.2", "26.3", "26.4"})
    @DisplayName("Every L1 and L2 row that applies to a host names a Fabric API member that host has, or a Retromod class that declares it")
    void everyRowTargetLinks(String host) throws Exception {
        registerRuntime(host);
        HostSurface surface = HostSurface.forHost(host);
        List<String> missing = new ArrayList<>();
        int checked = 0;
        for (FabricApi26Rows.Row row : FabricApi26Rows.bundled().rows()) {
            if (!List.of("L1", "L2").contains(row.batch()) || !row.appliesTo(host)) continue;
            checked++;
            String owner = row.newOwner();
            if (owner.startsWith("net/fabricmc/fabric/")) {
                boolean found = row.kind() == FabricApi26Rows.Kind.CLASS ? surface.hasClass(owner)
                        : surface.member(owner, row.newName(), row.newDesc()) != HostSurface.Presence.MISSING;
                if (!found) missing.add(row.oldOwner() + "." + row.oldName() + " -> " + owner + "." + row.newName());
            } else if (owner.startsWith("com/retromod/")) {
                if (!declares(owner, row.kind() == FabricApi26Rows.Kind.CLASS ? null : row.newName(), row.newDesc())) {
                    missing.add(row.oldOwner() + "." + row.oldName() + " -> " + owner + "." + row.newName());
                }
            }
        }
        assertTrue(checked >= 40, "the L1 and L2 rows went missing on " + host + ": " + checked);
        assertEquals(List.of(), missing, "on " + host);
    }

    @ParameterizedTest(name = "on {0}")
    @ValueSource(strings = {"26.1", "26.3", "26.4"})
    @DisplayName("Old v2 loot events and both callback shapes become the shared types, as lambdas and as typed calls")
    void lootEventsTakeTheSharedTypes(String host) {
        registerRuntime(host);
        ClassNode out = transform(mv -> {
            mv.visitFieldInsn(Opcodes.GETSTATIC, API + "loot/v2/LootTableEvents", "MODIFY", EVENT);
            mv.visitInsn(Opcodes.POP);
            // The 1.20.1 shape, as the remap leaves it, and the 1.21.1 shape.
            lambda(mv, API + "loot/v2/LootTableEvents$Modify", "modifyLootTable",
                    "(" + RESOURCES + MANAGER + ID + BUILDER + OLD_SOURCE + ")V");
            lambda(mv, API + "loot/v2/LootTableEvents$Modify", "modifyLootTable", "(" + KEY + BUILDER + OLD_SOURCE + ")V");
            lambda(mv, API + "loot/v1/event/LootTableLoadingCallback", "onLootTableLoading", "(" + RESOURCES + MANAGER + ID
                    + "L" + API + "loot/v1/FabricLootSupplierBuilder;L" + API + "loot/v1/event/LootTableLoadingCallback$LootTableSetter;)V");
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, API + "loot/v2/LootTableEvents$Modify", "modifyLootTable",
                    "(" + KEY + BUILDER + OLD_SOURCE + ")V", true);
        });
        assertEquals(List.of("GETSTATIC " + SHARED + "LegacyLootTableEvents.MODIFY"), fields(out));
        assertEquals(List.of(
                "modifyLegacyLootTableById (" + OBJECT.repeat(5) + ")V -> " + SHARED + "LegacyLootModify",
                "modifyLegacyLootTable (" + OBJECT.repeat(3) + ")V -> " + SHARED + "LegacyLootModify",
                "onLegacyLootTableLoading (" + OBJECT.repeat(5) + ")V -> " + SHARED + "LegacyLootTableLoadingCallback"),
                lambdas(out), "each lambda is built on the erased method of its own shape");
        assertEquals(List.of("INVOKEINTERFACE " + SHARED + "LegacyLootModify.modifyLegacyLootTable(" + OBJECT.repeat(3) + ")V"),
                calls(out));
    }

    @Test
    @DisplayName("Old loot builders reach the v3 and vanilla builders under their 26.x names")
    void lootBuildersReachTheirNewNames() {
        registerRuntime("26.3");
        String pool = "L" + LOOT + "LootPool;";
        String poolBuilder = "L" + LOOT + "LootPool$Builder;";
        String entry = "L" + LOOT + "entries/LootPoolEntryContainer;";
        String v1Pool = API + "loot/v1/FabricLootPoolBuilder";
        String v1Supplier = API + "loot/v1/FabricLootSupplierBuilder";
        ClassNode out = transform(mv -> {
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, v1Pool, "builder", "()L" + v1Pool + ";", false);
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, v1Pool, "withEntry", "(" + entry + ")L" + v1Pool + ";", false);
            mv.visitInsn(Opcodes.POP);
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitTypeInsn(Opcodes.CHECKCAST, v1Supplier);
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, v1Supplier, "withPool", "(" + pool + ")L" + v1Supplier + ";", false);
            mv.visitInsn(Opcodes.POP);
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitTypeInsn(Opcodes.CHECKCAST, API + "loot/v2/FabricLootPoolBuilder");
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, API + "loot/v2/FabricLootPoolBuilder", "with",
                    "(" + entry + ")" + poolBuilder, true);
            mv.visitInsn(Opcodes.POP);
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitTypeInsn(Opcodes.CHECKCAST, LOOT + "LootPool$Builder");
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, LOOT + "LootPool$Builder", "conditionally",
                    "(L" + LOOT + "predicates/LootItemCondition;)" + poolBuilder, false);
            mv.visitInsn(Opcodes.POP);
        });
        String v3Pool = API + "loot/v3/FabricLootPoolBuilder";
        String builders = "com/retromod/loaderapi/fabric/v26/loot/LegacyLootBuilders";
        assertEquals(List.of("INVOKESTATIC " + LOOT + "LootPool.lootPool()" + poolBuilder,
                "INVOKESTATIC " + builders + ".addEntry(" + OBJECT + OBJECT + ")" + OBJECT,
                "INVOKESTATIC " + builders + ".addPool(" + OBJECT + OBJECT + ")" + OBJECT,
                "INVOKEINTERFACE " + v3Pool + ".add(" + entry + ")" + poolBuilder,
                "INVOKESTATIC " + builders + ".addCondition(" + OBJECT + OBJECT + ")" + OBJECT),
                calls(out), "a call through the injected interface on the vanilla builder reaches it too");
        assertTrue(casts(out).contains(LOOT + "LootPool$Builder") && casts(out).contains(LOOT + "LootTable$Builder"),
                "the helpers return Object, so the builder types are restored");
    }

    @ParameterizedTest(name = "on {0}")
    @ValueSource(strings = {"26.3", "26.4"})
    @DisplayName("A 1.21.1 condition class keeps the shim's interface, which holds the test's lookup, and a typed test call reaches the helper")
    void conditionClassesGetTheHostTest(String host) {
        String condition = API + "resource/conditions/v1/ResourceCondition";
        String hostTest = host.equals("26.4") ? TEST_FROM_26_4 : TEST_UNTIL_26_3;
        // The runtime registers after the shims in the game and the CLI; it must not take the class's interface either way.
        for (boolean shimFirst : List.of(true, false)) {
            transformer.clearRedirectsForTesting();
            RetromodVersion.TARGET_MC_VERSION = host;
            if (shimFirst) new FabricLegacyRegistrationApiShim().registerRedirects(transformer);
            registerRuntime(host);
            if (!shimFirst) new FabricLegacyRegistrationApiShim().registerRedirects(transformer);
            transformer.setModSourceVersion("1.21.1");
            ClassNode out = transformImplementing(condition, mv -> {
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitTypeInsn(Opcodes.CHECKCAST, condition);
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, condition, "test", LootResourceRows.OLD_TEST, true);
                mv.visitInsn(Opcodes.POP);
            });
            String order = shimFirst ? "shim first" : "runtime first";
            assertEquals(List.of(FabricLegacyRegistrationApiShim.LEGACY_CONDITION), out.interfaces, order);
            assertEquals(List.of("INVOKESTATIC " + LootResourceRows.CONDITION_LOOKUPS + ".test(" + OBJECT + OBJECT + ")Z"),
                    calls(out), order);
            ClassNode legacy = node(transformer.getSyntheticClasses().get(FabricLegacyRegistrationApiShim.LEGACY_CONDITION));
            assertTrue(legacy.methods.stream().anyMatch(m -> m.name.equals("test") && m.desc.equals(hostTest)
                    && (m.access & Opcodes.ACC_ABSTRACT) == 0), "the interface answers the " + host + " host's test, " + order);
        }
    }

    @ParameterizedTest(name = "built for {0}")
    @ValueSource(strings = {"1.21.4", "26.3"})
    @DisplayName("On 26.4 a condition class built from 1.21.2 keeps its interface, so the lookup's class move retypes its test")
    void conditionClassFrom1212FollowsTheLookupMove(String built) {
        String condition = API + "resource/conditions/v1/ResourceCondition";
        // The 26.3 to 26.4 Minecraft shim moves the lookup class before the runtime registers.
        transformer.registerClassRedirect("net/minecraft/resources/RegistryOps$RegistryInfoLookup",
                "net/minecraft/core/HolderGetter$Provider");
        registerRuntime("26.4");
        transformer.setModSourceVersion(built);

        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, MOD_CLASS, null, "java/lang/Object", new String[]{condition});
        MethodVisitor test = cw.visitMethod(Opcodes.ACC_PUBLIC, "test", TEST_UNTIL_26_3, null, null);
        test.visitCode();
        // The class tests a nested condition with the lookup it was handed.
        test.visitInsn(Opcodes.ACONST_NULL);
        test.visitTypeInsn(Opcodes.CHECKCAST, condition);
        test.visitVarInsn(Opcodes.ALOAD, 1);
        test.visitMethodInsn(Opcodes.INVOKEINTERFACE, condition, "test", TEST_UNTIL_26_3, true);
        test.visitInsn(Opcodes.IRETURN);
        test.visitMaxs(0, 0);
        test.visitEnd();
        cw.visitEnd();
        byte[] bytes = cw.toByteArray();
        byte[] transformed = transformer.transformClass(bytes, MOD_CLASS);
        ClassNode out = node(transformed != null ? transformed : bytes);

        assertEquals(List.of(condition), out.interfaces, "a class built from 1.21.2 needs no old-shape bridge");
        assertTrue(out.methods.stream().anyMatch(m -> m.name.equals("test") && m.desc.equals(TEST_FROM_26_4)),
                "the class implements the 26.4 host's test");
        assertEquals(List.of("INVOKEINTERFACE " + condition + ".test" + TEST_FROM_26_4), calls(out));
    }

    @Test
    @DisplayName("A reload listener from before 1.21.2 gets the bridges that drop the profiler")
    void reloadListenerClassesGetTheBridge() {
        registerRuntime("26.3");
        transformer.setModSourceVersion("1.20.1");
        assertEquals(List.of(LootResourceRows.RELOAD_BRIDGE),
                transformImplementing(LootResourceRows.RELOAD_LISTENER, mv -> { }).interfaces);
        ClassNode load = node(transformer.getSyntheticClasses().get(LootResourceRows.LOAD_BRIDGE));
        assertTrue(load.methods.stream().anyMatch(m -> m.name.equals("load") && m.desc.equals(LootResourceRows.HOST_LOAD)
                && (m.access & Opcodes.ACC_ABSTRACT) == 0), "the host's load calls the old one");
        transformer.setModSourceVersion("1.21.4");
        assertEquals(List.of(LootResourceRows.RELOAD_LISTENER),
                transformImplementing(LootResourceRows.RELOAD_LISTENER, mv -> { }).interfaces);
    }

    @ParameterizedTest(name = "on {0}")
    @ValueSource(strings = {"26.1", "26.3", "26.4"})
    @DisplayName("Removed reload listener ids read Retromod's ids, typed back to Identifier; the ids 26.1 and 26.2 keep stay the host's")
    void reloadKeysReadTheHelper(String host) {
        registerRuntime(host);
        String keys = API + "resource/ResourceReloadListenerKeys";
        ClassNode out = transform(mv -> {
            mv.visitFieldInsn(Opcodes.GETSTATIC, keys, "TAGS", ID);
            mv.visitInsn(Opcodes.POP);
            mv.visitFieldInsn(Opcodes.GETSTATIC, keys, "RECIPES", ID);
            mv.visitInsn(Opcodes.POP);
        });
        String helper = LootResourceRows.RELOAD_KEYS;
        List<String> expected = host.equals("26.1")
                ? List.of("INVOKESTATIC " + helper + ".tags()" + OBJECT)
                : List.of("INVOKESTATIC " + helper + ".tags()" + OBJECT, "INVOKESTATIC " + helper + ".recipes()" + OBJECT);
        assertEquals(expected, calls(out));
        assertEquals(host.equals("26.1") ? List.of("GETSTATIC " + keys + ".RECIPES") : List.of(), fields(out));
        assertTrue(casts(out).stream().allMatch("net/minecraft/resources/Identifier"::equals) && !casts(out).isEmpty(),
                "the helper returns Object, so the caller's Identifier type is restored");
    }

    @Test
    @DisplayName("Callback descriptors are keyed as written and after the class moves")
    void callbackSpellings() {
        assertEquals(List.of("(" + RESOURCES + MANAGER + ")V",
                "(" + RESOURCES + "L" + LootResourceRows.LEGACY_LOOT_DATA + ";)V"),
                List.copyOf(LootResourceRows.spellings("(" + RESOURCES + MANAGER + ")V")));
        assertFalse(LootResourceRows.LOOT_CALLBACKS.isEmpty());
    }

    // ---- fixtures ----

    private void registerRuntime(String host) {
        RetromodVersion.TARGET_MC_VERSION = host;
        LoaderApiRuntime.prepareForced(transformer, new LoaderApiContext("fabric", host, LoaderApiContext.TransformPath.TEST, null));
    }

    private interface Body {
        void emit(MethodVisitor mv);
    }

    private ClassNode transform(Body body) {
        return transformClass(null, body);
    }

    private ClassNode transformImplementing(String iface, Body body) {
        return transformClass(iface, body);
    }

    private ClassNode transformClass(String iface, Body body) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, MOD_CLASS, null, "java/lang/Object",
                iface == null ? null : new String[]{iface});
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "run", "()V", null, null);
        mv.visitCode();
        body.emit(mv);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        byte[] bytes = cw.toByteArray();
        byte[] out = transformer.transformClass(bytes, MOD_CLASS);
        return node(out != null ? out : bytes);
    }

    /** A lambda of {@code iface} whose body is a static method of the mod with the same descriptor. */
    private static void lambda(MethodVisitor mv, String iface, String sam, String desc) {
        Handle factory = new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory",
                "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                        + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)"
                        + "Ljava/lang/invoke/CallSite;", false);
        Handle body = new Handle(Opcodes.H_INVOKESTATIC, MOD_CLASS, "lambda$" + sam, desc, false);
        mv.visitInvokeDynamicInsn(sam, "()L" + iface + ";", factory, Type.getMethodType(desc), body,
                Type.getMethodType(desc));
        mv.visitInsn(Opcodes.POP);
    }

    private static ClassNode node(byte[] bytes) {
        assertNotNull(bytes);
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static boolean declares(String owner, String name, String desc) throws Exception {
        try (InputStream in = LootResourceRowsTest.class.getClassLoader().getResourceAsStream(owner + ".class")) {
            if (in == null) return false;
            if (name == null) return true;
            ClassNode node = new ClassNode();
            new ClassReader(in).accept(node, ClassReader.SKIP_CODE);
            return node.methods.stream().anyMatch(m -> m.name.equals(name) && m.desc.equals(desc))
                    || node.fields.stream().anyMatch(f -> f.name.equals(name));
        }
    }

    private static List<String> calls(ClassNode node) {
        List<String> calls = new ArrayList<>();
        for (AbstractInsnNode insn : instructions(node)) {
            if (insn instanceof MethodInsnNode call) {
                String opcode = switch (call.getOpcode()) {
                    case Opcodes.INVOKESTATIC -> "INVOKESTATIC";
                    case Opcodes.INVOKEINTERFACE -> "INVOKEINTERFACE";
                    default -> "INVOKEVIRTUAL";
                };
                calls.add(opcode + " " + call.owner + "." + call.name + call.desc);
            }
        }
        return calls;
    }

    private static List<String> fields(ClassNode node) {
        List<String> fields = new ArrayList<>();
        for (AbstractInsnNode insn : instructions(node)) {
            if (insn instanceof FieldInsnNode field) fields.add("GETSTATIC " + field.owner + "." + field.name);
        }
        return fields;
    }

    private static List<String> casts(ClassNode node) {
        List<String> casts = new ArrayList<>();
        for (AbstractInsnNode insn : instructions(node)) {
            if (insn instanceof TypeInsnNode type && type.getOpcode() == Opcodes.CHECKCAST) casts.add(type.desc);
        }
        return casts;
    }

    private static List<String> lambdas(ClassNode node) {
        List<String> lambdas = new ArrayList<>();
        for (AbstractInsnNode insn : instructions(node)) {
            if (insn instanceof InvokeDynamicInsnNode indy) {
                lambdas.add(indy.name + " " + ((Type) indy.bsmArgs[0]).getDescriptor() + " -> "
                        + Type.getReturnType(indy.desc).getInternalName());
            }
        }
        return lambdas;
    }

    private static List<AbstractInsnNode> instructions(ClassNode node) {
        List<AbstractInsnNode> all = new ArrayList<>();
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) all.add(insn);
        }
        return all;
    }
}
