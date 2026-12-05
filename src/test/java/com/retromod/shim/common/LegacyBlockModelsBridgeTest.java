/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.retromod.shim.common.LegacyBlockModelsBridge.*;
import static org.junit.jupiter.api.Assertions.*;

/** Decocraft 3.0.9's 1.21.11 block models, parts and sprite lookups on a 26.x client, whose models give materials (#448). */
class LegacyBlockModelsBridgeTest {

    static final String L_SPRITE = "L" + SPRITE + ";";
    static final String L_MATERIAL = "L" + BAKED_MATERIAL + ";";
    static final String GET_DESC = "(L" + SPRITE_ID + ";L" + DEBUG_NAME + ";)" + L_SPRITE;
    static final String ADD_TEXTURE_DESC = "(Ljava/lang/String;L" + SPRITE_ID + ";)L" + SLOTS_BUILDER + ";";

    private String previousTarget;
    private RetromodTransformer transformer;

    @BeforeEach
    void setUp() {
        previousTarget = RetromodVersion.TARGET_MC_VERSION;
        RetromodVersion.TARGET_MC_VERSION = "26.1.2";
        transformer = RetromodTransformer.getInstance();
        transformer.clearRedirectsForTesting();
        transformer.setModSourceVersion("1.21.11");
    }

    @AfterEach
    void tearDown() {
        transformer.clearRedirectsForTesting();
        transformer.setModSourceVersion(null);
        RetromodVersion.TARGET_MC_VERSION = previousTarget;
    }

    @Test
    @DisplayName("each old model, part, baker, sprite getter and texture slot call reaches the helper")
    void oldCallsReachTheHelper() {
        LegacyBlockModelsBridge.register(transformer, host()::get);

        ClassNode out = node(transformer.transformClass(caller(), "test/models/Caller"));
        List<String> refs = refs(out);

        assertTrue(refs.contains(HELPER + ".particleIcon(L" + MODEL + ";)" + L_SPRITE), refs.toString());
        assertTrue(refs.contains(HELPER + ".particleIcon(L" + PART + ";)" + L_SPRITE), refs.toString());
        assertTrue(refs.contains(HELPER + ".sprites(L" + BAKER + ";)L" + SPRITE_GETTER + ";"), refs.toString());
        assertTrue(refs.contains(HELPER + ".get(L" + SPRITE_GETTER + ";" + GET_DESC.substring(1)), refs.toString());
        assertTrue(refs.contains(HELPER + ".addTexture(L" + SLOTS_BUILDER + ";" + ADD_TEXTURE_DESC.substring(1)), refs.toString());
        assertTrue(refs.contains(HELPER + ".blockOrItem()L" + IDENTIFIER + ";"), "the removed atlas id is read from the helper: " + refs);
        assertTrue(transformer.getSyntheticClasses().containsKey(HELPER), "the helper must ship with the mod");
    }

    @Test
    @DisplayName("an old model gets particleMaterial and materialFlags from its own particleIcon")
    void oldModelGetsTheMaterialMembers() {
        LegacyBlockModelsBridge.register(transformer, host()::get);

        ClassNode model = node(transformer.transformClass(implementor("test/models/BlockbenchModel", MODEL, false), "test/models/BlockbenchModel"));

        MethodNode material = method(model, "particleMaterial", "()" + L_MATERIAL);
        assertEquals(List.of("test/models/BlockbenchModel.particleIcon()" + L_SPRITE,
                HELPER + ".particleMaterial(" + L_SPRITE + ")" + L_MATERIAL), refs(material),
                "the host's particle material must come from the model's own sprite");
        assertEquals(List.of(HELPER + ".materialFlags(L" + MODEL + ";)I"), refs(method(model, "materialFlags", "()I")));
    }

    @Test
    @DisplayName("an old model part, such as Decocraft's anonymous part, gets the part forms of both members")
    void oldPartGetsThePartMembers() {
        LegacyBlockModelsBridge.register(transformer, host()::get);

        ClassNode part = node(transformer.transformClass(implementor("test/models/BlockbenchModel$1", PART, false), "test/models/BlockbenchModel$1"));

        assertNotNull(method(part, "particleMaterial", "()" + L_MATERIAL));
        assertEquals(List.of(HELPER + ".materialFlags(L" + PART + ";)I"), refs(method(part, "materialFlags", "()I")));
    }

    @Test
    @DisplayName("a model that already gives a material, or one from a 26.1 mod, is left as it is")
    void currentModelsAreLeftAlone() {
        LegacyBlockModelsBridge.register(transformer, host()::get);
        ClassNode current = node(transformer.transformClass(implementor("test/models/Current", MODEL, true), "test/models/Current"));
        assertEquals(1, current.methods.stream().filter(m -> m.name.equals("particleMaterial")).count());
        assertTrue(current.methods.stream().noneMatch(m -> m.name.equals("materialFlags")), "a current model keeps its own members");

        transformer.setModSourceVersion("26.1");
        byte[] newer = implementor("test/models/Newer", MODEL, false);
        ClassNode out = node(transformer.transformClass(newer, "test/models/Newer"));
        assertTrue(out.methods.stream().noneMatch(m -> m.name.equals("particleMaterial")), "a 26.1 mod writes its own material");
    }

    @Test
    @DisplayName("a host whose models still give particleIcon, as 1.21.11 does, gets nothing")
    void olderHostIsUntouched() {
        Map<String, ClassNode> host = host();
        host.get(MODEL).methods.add(new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "particleIcon", "()" + L_SPRITE, null, null));
        LegacyBlockModelsBridge.register(transformer, host::get);

        assertFalse(transformer.getSyntheticClasses().containsKey(HELPER));
        List<String> refs = refs(node(transformer.transformClass(caller(), "test/models/Caller")));
        assertTrue(refs.contains(MODEL + ".particleIcon()" + L_SPRITE), refs.toString());
    }

    /** A 26.x host with every member the helper calls, built from the helper's own references, and none of the old ones. */
    static Map<String, ClassNode> host() {
        Map<String, ClassNode> host = new HashMap<>();
        for (String name : RebuiltApiClasses.tree(HELPER)) {
            ClassNode helper = node(RebuiltApiClasses.read(name));
            for (MethodNode method : helper.methods) {
                for (RebuiltHostLinks.Ref ref : RebuiltHostLinks.refs(method)) addRef(host, ref);
            }
        }
        for (String type : List.of(MODEL, PART, BAKER, SPRITE_GETTER, SPRITE_ID, SLOTS_BUILDER, MODEL_MANAGER)) {
            host.computeIfAbsent(type, LegacyBlockModelsBridgeTest::named);
        }
        for (String type : List.of(MODEL, PART, BAKER, SPRITE_GETTER)) host.get(type).access |= Opcodes.ACC_INTERFACE;
        return host;
    }

    private static void addRef(Map<String, ClassNode> host, RebuiltHostLinks.Ref ref) {
        if (!RebuiltHostLinks.isHost(ref.owner())) return;
        ClassNode node = host.computeIfAbsent(ref.owner(), LegacyBlockModelsBridgeTest::named);
        if (ref.name() == null) return;
        if (ref.itf()) node.access |= Opcodes.ACC_INTERFACE;
        int access = Opcodes.ACC_PUBLIC | (ref.isStatic() ? Opcodes.ACC_STATIC : 0);
        if (ref.field()) {
            node.fields.add(new FieldNode(access, ref.name(), ref.desc(), null, null));
        } else {
            node.methods.add(new MethodNode(access, ref.name(), ref.desc(), null, null));
        }
        Type type = ref.field() ? Type.getType(ref.desc()) : Type.getMethodType(ref.desc());
        List<Type> named = new ArrayList<>(ref.field() ? List.of(type) : List.of(type.getArgumentTypes()));
        if (!ref.field()) named.add(type.getReturnType());
        for (Type each : named) {
            if (each.getSort() == Type.OBJECT && RebuiltHostLinks.isHost(each.getInternalName())) {
                host.computeIfAbsent(each.getInternalName(), LegacyBlockModelsBridgeTest::named);
            }
        }
    }

    private static ClassNode named(String name) {
        ClassNode node = new ClassNode();
        node.version = Opcodes.V21;
        node.access = Opcodes.ACC_PUBLIC;
        node.name = name;
        node.superName = "java/lang/Object";
        return node;
    }

    /** The old calls Decocraft's model classes make, after the remap gave them 26.x class names. */
    private static byte[] caller() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "test/models/Caller", null, "java/lang/Object", null);
        String desc = "(L" + MODEL + ";L" + PART + ";L" + BAKER + ";L" + SPRITE_ID + ";L" + DEBUG_NAME + ";L" + SLOTS_BUILDER + ";)V";
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "calls", desc, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, MODEL, "particleIcon", "()" + L_SPRITE, true);
        mv.visitInsn(Opcodes.POP);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, PART, "particleIcon", "()" + L_SPRITE, true);
        mv.visitInsn(Opcodes.POP);
        // baker.sprites().get(sprite, name)
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, BAKER, "sprites", "()L" + SPRITE_GETTER + ";", true);
        mv.visitVarInsn(Opcodes.ALOAD, 3);
        mv.visitVarInsn(Opcodes.ALOAD, 4);
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, SPRITE_GETTER, "get", GET_DESC, true);
        mv.visitInsn(Opcodes.POP);
        // builder.addTexture("particle", new SpriteId(ModelManager.BLOCK_OR_ITEM, ...)) in short
        mv.visitVarInsn(Opcodes.ALOAD, 5);
        mv.visitLdcInsn("particle");
        mv.visitVarInsn(Opcodes.ALOAD, 3);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, SLOTS_BUILDER, "addTexture", ADD_TEXTURE_DESC, false);
        mv.visitInsn(Opcodes.POP);
        mv.visitFieldInsn(Opcodes.GETSTATIC, MODEL_MANAGER, "BLOCK_OR_ITEM", "L" + IDENTIFIER + ";");
        mv.visitInsn(Opcodes.POP);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** A mod class that implements {@code type} with the old particleIcon, and with particleMaterial too when {@code current}. */
    private static byte[] implementor(String name, String type, boolean current) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", new String[]{type});
        MethodVisitor icon = cw.visitMethod(Opcodes.ACC_PUBLIC, "particleIcon", "()" + L_SPRITE, null, null);
        icon.visitCode();
        icon.visitInsn(Opcodes.ACONST_NULL);
        icon.visitInsn(Opcodes.ARETURN);
        icon.visitMaxs(0, 0);
        icon.visitEnd();
        if (current) {
            MethodVisitor material = cw.visitMethod(Opcodes.ACC_PUBLIC, "particleMaterial", "()" + L_MATERIAL, null, null);
            material.visitCode();
            material.visitInsn(Opcodes.ACONST_NULL);
            material.visitInsn(Opcodes.ARETURN);
            material.visitMaxs(0, 0);
            material.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name, String desc) {
        return node.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(desc)).findFirst()
                .orElseThrow(() -> new AssertionError("no " + name + desc + " in " + node.name));
    }

    private static List<String> refs(ClassNode node) {
        List<String> refs = new ArrayList<>();
        for (MethodNode method : node.methods) refs.addAll(refs(method));
        return refs;
    }

    private static List<String> refs(MethodNode method) {
        List<String> refs = new ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call) refs.add(call.owner + "." + call.name + call.desc);
            else if (insn instanceof FieldInsnNode field) refs.add(field.owner + "." + field.name);
        }
        return refs;
    }
}
