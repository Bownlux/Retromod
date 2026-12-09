/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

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
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** NeoForge 1.21.x item and block registrations that pass properties directly, on NeoForge 26.1 and newer. */
class LegacyDeferredPropertiesBridgeTest {

    private static final String PROPERTIES = "net/minecraft/world/item/Item$Properties";
    private static final String DEFERRED_ITEM = "net/neoforged/neoforge/registries/DeferredItem";
    private static final String SIMPLE_ITEM = "(Ljava/lang/String;L" + PROPERTIES + ";)L" + DEFERRED_ITEM + ";";

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;
    private final boolean savedForge = McReflect.isForceForge();
    private final boolean savedNeoForge = McReflect.isForceNeoForge();

    @BeforeEach
    void neoForge263() {
        McReflect.setForceForge(false);
        McReflect.setForceNeoForge(true);
        RetromodVersion.TARGET_MC_VERSION = "26.3";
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
    @DisplayName("Deeper and Darker's registerSimpleItem(name, properties) goes to the static form on 26.1 and newer")
    void oldCallGoesToTheStaticForm() {
        LegacyDeferredPropertiesBridge.register(transformer);
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V21, ACC_PUBLIC | ACC_SUPER, "mod/Items", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "shard",
                "(L" + LegacyDeferredPropertiesBridge.ITEMS + ";L" + PROPERTIES + ";)Ljava/lang/Object;", null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitLdcInsn("echo_shard");
        mv.visitVarInsn(ALOAD, 1);
        mv.visitMethodInsn(INVOKEVIRTUAL, LegacyDeferredPropertiesBridge.ITEMS, "registerSimpleItem", SIMPLE_ITEM, false);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();

        ClassNode node = new ClassNode();
        new ClassReader(transformer.transformClass(cw.toByteArray(), "mod/Items.class")).accept(node, 0);
        MethodInsnNode call = (MethodInsnNode) java.util.Arrays.stream(node.methods.get(0).instructions.toArray())
                .filter(insn -> insn instanceof MethodInsnNode).findFirst().orElseThrow();
        assertEquals(LegacyDeferredPropertiesBridge.CALLS + ".registerSimpleItem(L" + LegacyDeferredPropertiesBridge.ITEMS + ";"
                + SIMPLE_ITEM.substring(1), call.owner + "." + call.name + call.desc);
        assertEquals(INVOKESTATIC, call.getOpcode());
    }

    @Test
    @DisplayName("NeoForge 1.21.11, which still takes the properties, is left alone")
    void olderTargetIsLeftAlone() {
        RetromodVersion.TARGET_MC_VERSION = "1.21.11";
        LegacyDeferredPropertiesBridge.register(transformer);
        assertFalse(transformer.getSyntheticClasses().containsKey(LegacyDeferredPropertiesBridge.CALLS));
    }

    /** Stand-ins for the host's item register and deferred item. */
    public static final class Register {
        public Supplier<?> received;
        public String name;
        public Object registerSimpleItem(String name, Supplier<?> properties) {
            this.name = name;
            this.received = properties;
            return "deferred " + name;
        }
    }

    @Test
    @DisplayName("The static form hands the host the same properties through a supplier")
    void staticFormPassesTheProperties() throws Exception {
        byte[] generated = LegacyDeferredPropertiesBridge.generate(List.<String[]>of(LegacyDeferredPropertiesBridge.FORMS[0]));
        String register = Register.class.getName().replace('.', '/');
        ClassWriter remapped = new ClassWriter(0);
        new ClassReader(generated).accept(new ClassRemapper(remapped, new SimpleRemapper(Map.of(
                LegacyDeferredPropertiesBridge.ITEMS, register, PROPERTIES, "java/lang/Object",
                DEFERRED_ITEM, "java/lang/Object"))), 0);
        Class<?> calls = new ClassLoader(getClass().getClassLoader()) {
            Class<?> define(byte[] bytes) { return defineClass(null, bytes, 0, bytes.length); }
        }.define(remapped.toByteArray());
        Method form = calls.getMethod("registerSimpleItem", Register.class, String.class, Object.class);
        Register host = new Register();
        Object properties = new Object();

        assertEquals("deferred echo_shard", form.invoke(null, host, "echo_shard", properties));
        assertEquals("echo_shard", host.name);
        assertSame(properties, host.received.get(), "the host sets the item id on the mod's own properties");
    }
}
