/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.forge;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.util.McReflect;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.List;
import java.util.Map;

import static com.retromod.shim.forge.LegacyNeoIngredientBridge.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** Forge 1.20.1's custom ingredients and serializers on NeoForge 1.21.11 and 26.3, where Ingredient is final. */
class LegacyNeoIngredientBridgeTest {

    private static final String JSON = "Lcom/google/gson/JsonObject;";
    private static final String BUFFER = "Lnet/minecraft/network/FriendlyByteBuf;";
    private static final String STREAM_CTOR = "(Ljava/util/stream/Stream;)V";
    private static final String ID = "Lnet/minecraft/resources/Identifier;";
    private static final String CRAFTING_HELPER = "net/minecraftforge/common/crafting/CraftingHelper";

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;
    private final boolean savedForge = McReflect.isForceForge();
    private final boolean savedNeoForge = McReflect.isForceNeoForge();

    @BeforeEach
    void neoForgeTarget() {
        McReflect.setForceForge(false);
        McReflect.setForceNeoForge(true);
        RetromodVersion.TARGET_MC_VERSION = "1.21.11";
        transformer.clearRedirectsForTesting();
    }

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        McReflect.setForceForge(savedForge);
        McReflect.setForceNeoForge(savedNeoForge);
        transformer.clearRedirectsForTesting();
    }

    @Test
    @DisplayName("NeoForge with the items() custom ingredient takes the serializer, base and the removed values")
    void registersOnNeoForgeWithItemsShape() {
        register(true);

        Map<String, String> redirects = transformer.getClassRedirects();
        assertEquals(SERIALIZER, redirects.get(OLD_SERIALIZER));
        assertEquals(BASE, redirects.get(OLD_ABSTRACT));
        assertEquals(ITEM_VALUE, redirects.get(INGREDIENT + "$ItemValue"));
        assertEquals(TAG_VALUE, redirects.get(INGREDIENT + "$TagValue"));
        assertEquals(COMPOUND, redirects.get(OLD_COMPOUND), "a mod's own compound ingredient subclass needs a class to extend");
        for (String rebuilt : List.of(SERIALIZER, SERIALIZERS, BASE, VALUE, ITEM_VALUE, TAG_VALUE, COMPOUND,
                "com/retromod/legacyapi/neoforge/crafting/LegacyNeoIngredientCodec")) {
            assertTrue(transformer.getSyntheticClasses().containsKey(rebuilt), rebuilt + " is embedded");
        }
    }

    @Test
    @DisplayName("NeoForge 1.21.1's getItems() shape, a host before Identifier, and a Forge target take no part of the bridge")
    void otherHostsAreLeftAlone() {
        register(false);
        assertNull(transformer.getClassRedirects().get(OLD_SERIALIZER), "NeoForge 1.21.1 lists stacks, not items");

        register(true, false);
        assertNull(transformer.getClassRedirects().get(OLD_SERIALIZER),
                "the rebuilt classes name Identifier, which hosts before 1.21.11 lack");

        McReflect.setForceNeoForge(false);
        McReflect.setForceForge(true);
        register(true);
        assertNull(transformer.getClassRedirects().get(OLD_SERIALIZER), "Forge keeps its own bridge");
    }

    @Test
    @DisplayName("A subclass of Forge's CompoundIngredient extends the rebuilt one, whose constructor takes the children")
    void compoundIngredientSubclassExtendsTheRebuiltOne() throws Exception {
        register(true);
        String list = "(Ljava/util/List;)V";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_SUPER, "mod/CommonSetup$2", null, OLD_COMPOUND, null);
        MethodVisitor init = cw.visitMethod(0, "<init>", list, null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitVarInsn(ALOAD, 1);
        init.visitMethodInsn(INVOKESPECIAL, OLD_COMPOUND, "<init>", list, false);
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        cw.visitEnd();

        ClassNode node = transform(cw.toByteArray(), "mod/CommonSetup$2");
        assertEquals(COMPOUND, node.superName);
        ClassNode rebuilt = node(transformer.getSyntheticClasses().get(COMPOUND));
        assertEquals(BASE, rebuilt.superName);
        assertNotNull(method(rebuilt, "<init>", list), "the subclass's super call must link");
        assertNotNull(method(rebuilt, "getChildren", "()Ljava/util/Collection;"),
                "the animal food setters read a compound's children");
    }

    @Test
    @DisplayName("An old ingredient that extended the final Ingredient extends the custom ingredient base")
    void oldIngredientExtendsTheBase() {
        register(true);
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, "mod/ToolIngredient", null, INGREDIENT, null);
        MethodVisitor init = cw.visitMethod(ACC_PUBLIC, "<init>", STREAM_CTOR, null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitVarInsn(ALOAD, 1);
        init.visitMethodInsn(INVOKESPECIAL, INGREDIENT, "<init>", STREAM_CTOR, false);
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        MethodVisitor getter = cw.visitMethod(ACC_PUBLIC, "getSerializer", "()L" + OLD_SERIALIZER + ";", null, null);
        getter.visitCode();
        getter.visitInsn(ACONST_NULL);
        getter.visitInsn(ARETURN);
        getter.visitMaxs(0, 0);
        getter.visitEnd();
        cw.visitEnd();

        ClassNode node = transform(cw.toByteArray(), "mod/ToolIngredient");
        assertEquals(BASE, node.superName);
        MethodInsnNode superCall = calls(method(node, "<init>", STREAM_CTOR)).get(0);
        assertEquals(BASE + ".<init>" + STREAM_CTOR, superCall.owner + "." + superCall.name + superCall.desc);
        assertNotNull(method(node, "getSerializer", "()L" + SERIALIZER + ";"),
                "the old getSerializer overrides the base's, which answers the ingredient type");
    }

    @Test
    @DisplayName("An old serializer's Ingredient-typed parse and write take and return Object, the rebuilt erasure")
    void serializerBridgesTakeObject() {
        register(true);
        String own = "Lmod/ToolIngredient;";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, "mod/ToolSerializer", null, "java/lang/Object", new String[]{OLD_SERIALIZER});
        stub(cw, ACC_PUBLIC, "parse", "(" + JSON + ")" + own);
        bridge(cw, "parse", "(" + JSON + ")L" + INGREDIENT + ";", "(" + JSON + ")" + own, false);
        stub(cw, ACC_PUBLIC, "write", "(" + BUFFER + own + ")V");
        bridge(cw, "write", "(" + BUFFER + "L" + INGREDIENT + ";)V", "(" + BUFFER + own + ")V", true);
        cw.visitEnd();

        ClassNode node = transform(cw.toByteArray(), "mod/ToolSerializer");
        assertEquals(List.of(SERIALIZER), node.interfaces);
        assertNotNull(method(node, "parse", "(" + JSON + ")Ljava/lang/Object;"), "the parse bridge returns Object");
        assertNotNull(method(node, "write", "(" + BUFFER + "Ljava/lang/Object;)V"), "the write bridge takes Object");
        assertNotNull(method(node, "parse", "(" + JSON + ")" + own), "the mod's own parse keeps its type");
        assertNull(method(node, "parse", "(" + JSON + ")L" + INGREDIENT + ";"));
    }

    @Test
    @DisplayName("Offline, CraftingHelper's stand-in registers old ingredient serializers through the rebuilt classes")
    void craftingHelperRegistersThroughTheRebuiltSerializers() {
        ForgeNeoForgeSynthetics.registerAll(transformer, "1.21.11");

        ClassNode helper = node(transformer.getSyntheticClasses().get(CRAFTING_HELPER));
        String serializer = "L" + SERIALIZER + ";";
        assertNotNull(method(helper, "register", "(" + ID + serializer + ")" + serializer));
        assertNotNull(method(helper, "getID", "(" + serializer + ")" + ID));
        MethodInsnNode delegate = calls(method(helper, "register", "(" + ID + serializer + ")" + serializer)).get(0);
        assertEquals(SERIALIZERS, delegate.owner);
        assertTrue(transformer.getSyntheticClasses().containsKey(SERIALIZERS), "the stand-in's target is embedded");
    }

    @Test
    @DisplayName("Each @Mod constructor of a jar that names the old serializer starts the jar's listener")
    void modConstructorsWatchForRegistration() {
        assertNotNull(LegacyNeoIngredientBridge.plan(Map.of("mod/A", OLD_SERIALIZER.getBytes()), Map.of()));
        assertNull(LegacyNeoIngredientBridge.plan(Map.of("mod/A", "nothing here".getBytes()), Map.of()));
    }

    // ---- helpers ------------------------------------------------------------------------

    /** Registers against a 1.21.11 host whose custom ingredient has the items() shape, or 1.21.1's getItems(). */
    private void register(boolean itemsShape) {
        register(itemsShape, true);
    }

    /** Registers against a host with that custom ingredient shape, and with or without 1.21.11's Identifier. */
    private void register(boolean itemsShape, boolean identifier) {
        ClassNode custom = new ClassNode();
        MethodNode list = new MethodNode(ACC_PUBLIC | ACC_ABSTRACT, itemsShape ? "items" : "getItems",
                "()Ljava/util/stream/Stream;", null, null);
        custom.methods.add(list);
        ClassNode id = new ClassNode();
        LegacyNeoIngredientBridge.register(transformer,
                name -> name.equals(CUSTOM) ? custom : identifier && name.equals(IDENTIFIER) ? id : null);
    }

    private ClassNode transform(byte[] bytes, String name) {
        return node(transformer.transformClass(bytes, name + ".class"));
    }

    private static void stub(ClassWriter cw, int access, String name, String desc) {
        MethodVisitor mv = cw.visitMethod(access, name, desc, null, null);
        mv.visitCode();
        if (desc.endsWith(")V")) {
            mv.visitInsn(RETURN);
        } else {
            mv.visitInsn(ACONST_NULL);
            mv.visitInsn(ARETURN);
        }
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /** javac's bridge for the old generic bound: casts the ingredient argument and calls the mod's own method. */
    private static void bridge(ClassWriter cw, String name, String desc, String target, boolean write) {
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_BRIDGE | ACC_SYNTHETIC, name, desc, null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitVarInsn(ALOAD, 1);
        if (write) {
            mv.visitVarInsn(ALOAD, 2);
            mv.visitTypeInsn(CHECKCAST, "mod/ToolIngredient");
        }
        mv.visitMethodInsn(INVOKEVIRTUAL, "mod/ToolSerializer", name, target, false);
        mv.visitInsn(write ? RETURN : ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name, String desc) {
        return node.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(desc)).findFirst().orElse(null);
    }

    private static List<MethodInsnNode> calls(MethodNode method) {
        assertNotNull(method);
        return java.util.Arrays.stream(method.instructions.toArray())
                .filter(insn -> insn instanceof MethodInsnNode).map(insn -> (MethodInsnNode) insn).toList();
    }
}
