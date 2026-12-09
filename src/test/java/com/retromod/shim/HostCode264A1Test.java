/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.shim.common.LegacyItemConstructorBridge;
import com.retromod.shim.common.LegacyItems264;
import com.retromod.shim.common.LegacySpawnEggBridge;
import com.retromod.shim.common.RemovedBaseToParentBridge;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.BasicVerifier;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** On 26.4 Retromod's own item classes, and the mods that make the same calls, reach the entity type through the item's properties. */
class HostCode264A1Test {

    private static final String PROPS = "net/minecraft/world/item/Item$Properties";
    private static final String ENTITY_TYPE = "net/minecraft/world/entity/EntityType";
    private static final String STACK = "net/minecraft/world/item/ItemStack";
    private static final String BOAT_ITEM = "net/minecraft/world/item/BoatItem";
    private static final String SPAWN_EGG = "net/minecraft/world/item/SpawnEggItem";
    private static final String BUILT_IN = "net/minecraft/core/registries/BuiltInRegistries";
    private static final String OLD_BOAT_TYPE = "net/minecraft/world/entity/vehicle/Boat$Type";
    private static final String TYPED_BOAT = "(L" + ENTITY_TYPE + ";L" + PROPS + ";)V";
    private static final String PROPERTIES_BOAT = "(L" + PROPS + ";)V";
    private static final String GET_TYPE = "(L" + STACK + ";)L" + ENTITY_TYPE + ";";
    private static final String LOOKUP = "(Lnet/minecraft/core/Registry;)Lnet/minecraft/core/HolderGetter;";
    private static final String PROBE = "com/retromod/generated/HostCode264A1Probe";
    private static final String PROJECTILE_BASE = "net/minecraft/core/dispenser/AbstractProjectileDispenseBehavior";

    private final String previousHost = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void reset() {
        RetromodVersion.TARGET_MC_VERSION = previousHost;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    private static RetromodTransformer on(String host) {
        RetromodVersion.TARGET_MC_VERSION = host;
        RetromodTransformer t = RetromodTransformer.getInstance();
        t.clearRedirectsForTesting();
        return t;
    }

    /** Registers the 26.4 item repairs the way the 26.4 shim does, so they reach Retromod's own classes too. */
    private static void register264(RetromodTransformer t) {
        t.registerAlsoForHostCode(() -> LegacyItems264.register(t));
    }

    @Test
    void theSpawnEggBridgeNamesTheEntityThroughSpawnsOn264() {
        RetromodTransformer t = on("26.4");
        LegacySpawnEggBridge.register(t);
        register264(t);

        ClassNode bridge = read(t.getSyntheticClassesForHost().get(LegacySpawnEggBridge.INTERNAL));
        assertEquals(List.of(PROPS + ".spawns"), calls(method(bridge, "properties")),
                "26.4 renamed Properties.spawnEgg to spawns");
        assertEquals(List.of(PROPS + ".spawnEgg"), calls(method(read(t.getSyntheticClasses().get(LegacySpawnEggBridge.INTERNAL)), "properties")),
                "the registered bytes stay as generated for older hosts");
    }

    @Test
    void aStaticSpawnEggTypeReadGoesToTypedEntityData() {
        RetromodTransformer t = on("26.4");
        t.registerSyntheticClass(PROBE, probe("(L" + STACK + ";)Ljava/lang/Object;", mv -> {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, SPAWN_EGG, "getType", GET_TYPE, false);
            mv.visitInsn(Opcodes.ARETURN);
        }));
        register264(t);

        MethodInsnNode call = firstCall(method(read(t.getSyntheticClassesForHost().get(PROBE)), "run"));
        assertEquals("net/minecraft/world/item/component/TypedEntityData", call.owner);
        assertEquals(GET_TYPE, call.desc);
        assertEquals(Opcodes.INVOKESTATIC, call.getOpcode());
    }

    @Test
    void anOldInstanceSpawnEggTypeReadIsNeverSentToTheStaticReplacement() {
        RetromodTransformer t = on("26.4");
        register264(t);
        byte[] mod = modClass("mod/EggReader", "(L" + SPAWN_EGG + ";L" + STACK + ";)Ljava/lang/Object;", mv -> {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, SPAWN_EGG, "getType", GET_TYPE, false);
            mv.visitInsn(Opcodes.ARETURN);
        });

        MethodInsnNode call = firstCall(method(read(t.transformClass(mod, "mod/EggReader")), "run"));
        assertFalse(call.owner.endsWith("TypedEntityData"), "a static target cannot take the old call's receiver: " + call.owner);
    }

    @Test
    void theBootstrapRegistrationLookupGoesToTheRebuiltCall() {
        RetromodTransformer t = on("26.4");
        t.registerSyntheticClass(PROBE, probe("(Lnet/minecraft/core/Registry;)Ljava/lang/Object;", mv -> {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, BUILT_IN, "acquireBootstrapRegistrationLookup", LOOKUP, false);
            mv.visitInsn(Opcodes.ARETURN);
        }));
        register264(t);

        MethodInsnNode call = firstCall(method(read(t.getSyntheticClassesForHost().get(PROBE)), "run"));
        assertEquals("com/retromod/legacyapi/minecraft/core/registries/LegacyBuiltInRegistries", call.owner);
        assertEquals("acquireBootstrapRegistrationLookup", call.name);
        assertEquals(LOOKUP, call.desc);
    }

    @Test
    void theBoatFactoryPutsTheOakBoatOnThePropertiesOn264() {
        RetromodTransformer t = on("26.4");
        LegacyItemConstructorBridge.register(t);

        MethodNode boatItem = method(read(t.getSyntheticClasses().get(LegacyItemConstructorBridge.INTERNAL)), "boatItem");
        MethodInsnNode construct = lastCall(boatItem, BOAT_ITEM, "<init>");
        assertEquals(PROPERTIES_BOAT, construct.desc, "26.4's BoatItem takes the properties alone");
        assertEquals(PROPS + ".spawns", name((MethodInsnNode) construct.getPrevious()));
        analyze(boatItem);
    }

    @Test
    void theBoatFactoryKeepsTheTypedConstructorOn263() {
        RetromodTransformer t = on("26.3");
        LegacyItemConstructorBridge.register(t);

        MethodNode boatItem = method(read(t.getSyntheticClasses().get(LegacyItemConstructorBridge.INTERNAL)), "boatItem");
        assertEquals(TYPED_BOAT, lastCall(boatItem, BOAT_ITEM, "<init>").desc);
        assertFalse(calls(boatItem).contains(PROPS + ".spawns"), "26.3 has no Properties.spawns");
    }

    @Test
    void aPre1212BoatSubclassPassesTheTypedPropertiesOn264() {
        RetromodTransformer t = on("26.4");
        LegacyItemConstructorBridge.register(t);
        String desc = "(ZL" + OLD_BOAT_TYPE + ";L" + PROPS + ";)V";
        byte[] mod = boatSubclass("mod/OldBoatItem", "(ZL" + PROPS + ";)V", desc, mv -> {
            mv.visitVarInsn(Opcodes.ILOAD, 1);
            mv.visitFieldInsn(Opcodes.GETSTATIC, OLD_BOAT_TYPE, "MANGROVE", "L" + OLD_BOAT_TYPE + ";");
            mv.visitVarInsn(Opcodes.ALOAD, 2);
        });

        MethodNode init = method(read(t.transformClass(mod, "mod/OldBoatItem")), "<init>");
        MethodInsnNode superCall = lastCall(init, BOAT_ITEM, "<init>");
        assertEquals(PROPERTIES_BOAT, superCall.desc);
        assertEquals(PROPS + ".spawns", name((MethodInsnNode) superCall.getPrevious()));
        analyze(init);
    }

    @Test
    void aTypedBoatConstructionFromA263ModGoesThroughTheFactory() {
        RetromodTransformer t = on("26.4");
        register264(t);
        byte[] mod = modClass("mod/Boats", "(L" + ENTITY_TYPE + ";L" + PROPS + ";)Ljava/lang/Object;", mv -> {
            mv.visitTypeInsn(Opcodes.NEW, BOAT_ITEM);
            mv.visitInsn(Opcodes.DUP);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitMethodInsn(Opcodes.INVOKESPECIAL, BOAT_ITEM, "<init>", TYPED_BOAT, false);
            mv.visitInsn(Opcodes.ARETURN);
        });

        List<String> made = calls(method(read(t.transformClass(mod, "mod/Boats")), "run"));
        assertTrue(made.contains("com/retromod/legacyapi/minecraft/world/item/LegacyBoatItems.create"), made.toString());
        assertFalse(made.contains(BOAT_ITEM + ".<init>"), "the removed constructor must not survive: " + made);
    }

    @Test
    void aTypedBoatSubclassFromA263ModPassesTheTypedProperties() {
        RetromodTransformer t = on("26.4");
        register264(t);
        byte[] mod = boatSubclass("mod/ModBoatItem", TYPED_BOAT, TYPED_BOAT, mv -> {
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitVarInsn(Opcodes.ALOAD, 2);
        });

        MethodNode init = method(read(t.transformClass(mod, "mod/ModBoatItem")), "<init>");
        MethodInsnNode superCall = lastCall(init, BOAT_ITEM, "<init>");
        assertEquals(PROPERTIES_BOAT, superCall.desc);
        assertEquals(PROPS + ".spawns", name((MethodInsnNode) superCall.getPrevious()));
        assertEquals(Opcodes.SWAP, superCall.getPrevious().getPrevious().getOpcode(), "the properties move above the type");
        analyze(init);
    }

    @Test
    void theProjectileDispenseBaseIsRebasedOnlyWhileItsParentExists() {
        RetromodTransformer t = on("26.3");
        RemovedBaseToParentBridge.register(t);
        assertTrue(t.getSuperclassRebaseSources().contains(PROJECTILE_BASE), "26.3 still has DefaultDispenseItemBehavior");

        t = on("26.4");
        RemovedBaseToParentBridge.register(t);
        assertFalse(t.getSuperclassRebaseSources().contains(PROJECTILE_BASE),
                "26.4 has no DefaultDispenseItemBehavior, so a generated base would not load");
        assertFalse(t.getSyntheticClasses().containsKey("com/retromod/generated/LegacyAbstractProjectileDispenseBehavior"));
    }

    /** A Retromod-style class with one static {@code run} method whose body {@code body} writes. */
    private static byte[] probe(String desc, Consumer<MethodVisitor> body) {
        return classWithRun(PROBE, desc, body);
    }

    private static byte[] modClass(String name, String desc, Consumer<MethodVisitor> body) {
        return classWithRun(name, desc, body);
    }

    private static byte[] classWithRun(String name, String desc, Consumer<MethodVisitor> body) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, name, null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "run", desc, null, null);
        mv.visitCode();
        body.accept(mv);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** {@code class name extends BoatItem { name(ctorDesc) { super(args...); } }}, with {@code superDesc} as compiled. */
    private static byte[] boatSubclass(String name, String ctorDesc, String superDesc, Consumer<MethodVisitor> args) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, name, null, BOAT_ITEM, null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", ctorDesc, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        args.accept(mv);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, BOAT_ITEM, "<init>", superDesc, false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static ClassNode read(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst()
                .orElseThrow(() -> new AssertionError(node.name + " has no method " + name));
    }

    private static String name(MethodInsnNode call) {
        return call.owner + "." + call.name;
    }

    private static List<String> calls(MethodNode method) {
        List<String> calls = new ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call) calls.add(name(call));
        }
        return calls;
    }

    private static MethodInsnNode firstCall(MethodNode method) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call) return call;
        }
        throw new AssertionError(method.name + " makes no call");
    }

    private static MethodInsnNode lastCall(MethodNode method, String owner, String name) {
        MethodInsnNode last = null;
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(owner) && call.name.equals(name)) last = call;
        }
        if (last == null) throw new AssertionError(method.name + " never calls " + owner + "." + name);
        return last;
    }

    /** Stack heights and basic value kinds only: Minecraft is not on the test classpath for a full check. */
    private static void analyze(MethodNode method) {
        try {
            new Analyzer<>(new BasicVerifier()).analyze("mod/Analyzed", method);
        } catch (AnalyzerException e) {
            throw new AssertionError(method.name + method.desc + ": " + e.getMessage(), e);
        }
    }
}
