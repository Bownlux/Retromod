/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.shim.fabric.Fabric_1_20_6_to_1_21;
import com.retromod.shim.fabric.Fabric_1_21_1_to_1_21_2;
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
import org.objectweb.asm.tree.analysis.BasicVerifier;

import java.util.Map;

import static com.retromod.shim.common.LegacyDyeColorBridge.*;
import static org.junit.jupiter.api.Assertions.*;

/** A 1.20.1 mod reading a dye's diffuse color as three floats, against the 1.21 ARGB int. */
class LegacyDyeColorBridgeTest {

    private final String previousHost = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void reset() {
        RetromodVersion.TARGET_MC_VERSION = previousHost;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    void theFloatColorCallGoesThroughTheHelper() {
        RetromodTransformer transformer = RetromodTransformer.getInstance();
        transformer.clearRedirectsForTesting();
        registerRedirects(transformer);

        ClassNode node = node(transformer.transformClass(legacyCaller(), "test/DyedLayer.class"));

        MethodInsnNode call = null;
        for (AbstractInsnNode insn : node.methods.get(0).instructions.toArray()) {
            if (insn instanceof MethodInsnNode method) call = method;
        }
        assertNotNull(call);
        assertEquals(Opcodes.INVOKESTATIC, call.getOpcode(), "the helper is static");
        assertEquals(HELPER + "." + OLD_NAME + HELPER_DESC, call.owner + "." + call.name + call.desc);
    }

    @Test
    void theHelperIsStructurallyValid() throws Exception {
        ClassNode helper = node(generateHelper());
        for (MethodNode method : helper.methods) {
            new Analyzer<>(new BasicVerifier()).analyze(helper.name, method);
        }
    }

    @Test
    void theRemappedFabricCallGoesThroughTheHelper() {
        RetromodTransformer transformer = RetromodTransformer.getInstance();
        transformer.clearRedirectsForTesting();
        registerRedirects(transformer);

        // A Fabric 1.20.x mod's method_7787()[F arrives on 26.x as getTextureDiffuseColor()[F.
        MethodInsnNode call = lastCall(transformer.transformClass(
                caller(DYE_COLOR, NEW_NAME, OLD_DESC), "test/DyedLayer.class"));

        assertEquals(Opcodes.INVOKESTATIC, call.getOpcode());
        assertEquals(HELPER + "." + OLD_NAME + HELPER_DESC, call.owner + "." + call.name + call.desc);
    }

    @Test
    void theIntColorCallOfANewerModIsLeftAlone() {
        RetromodTransformer transformer = RetromodTransformer.getInstance();
        transformer.clearRedirectsForTesting();
        registerRedirects(transformer);

        MethodInsnNode call = lastCall(transformer.transformClass(
                caller(DYE_COLOR, NEW_NAME, "()I"), "test/DyedLayer.class"));

        assertEquals(DYE_COLOR + "." + NEW_NAME + "()I", call.owner + "." + call.name + call.desc,
                "a mod built for 1.21 or newer already calls the host's int getter");
    }

    @Test
    void anIntermediaryCallerReachesTheHelperOn26x() {
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        RetromodTransformer transformer = RetromodTransformer.getInstance();
        transformer.clearRedirectsForTesting();
        transformer.registerIntermediaryNameMappings(Map.of(INTERMEDIARY_NAME, NEW_NAME), Map.of());
        transformer.registerClassRedirect(INTERMEDIARY_DYE_COLOR, DYE_COLOR);
        LegacyDyeColorBridge.register(transformer);

        MethodInsnNode call = lastCall(transformer.transformClass(
                caller(INTERMEDIARY_DYE_COLOR, INTERMEDIARY_NAME, OLD_DESC), "test/DyedLayer.class"));

        assertEquals(HELPER + "." + OLD_NAME + HELPER_DESC, call.owner + "." + call.name + call.desc,
                "26.x has only the int getter, so the remapped float call must use the helper");
    }

    @Test
    void fabricRegistersTheMojangBridgeOnlyOn26x() {
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        RetromodTransformer transformer = RetromodTransformer.getInstance();
        transformer.clearRedirectsForTesting();
        new Fabric_1_21_1_to_1_21_2().registerRedirects(transformer);
        assertTrue(transformer.getSyntheticClasses().containsKey(HELPER));

        // An intermediary host never sees the Mojang name.
        RetromodVersion.TARGET_MC_VERSION = "1.21.4";
        transformer.clearRedirectsForTesting();
        new Fabric_1_21_1_to_1_21_2().registerRedirects(transformer);
        assertFalse(transformer.getSyntheticClasses().containsKey(HELPER));
    }

    @Test
    void fabricRegistersTheIntermediaryBridgeOnlyBefore26x() throws Exception {
        RetromodTransformer.MethodKey key =
                new RetromodTransformer.MethodKey(INTERMEDIARY_DYE_COLOR, INTERMEDIARY_NAME, OLD_DESC);
        RetromodVersion.TARGET_MC_VERSION = "1.21.4";
        RetromodTransformer transformer = RetromodTransformer.getInstance();
        transformer.clearRedirectsForTesting();
        new Fabric_1_20_6_to_1_21().registerRedirects(transformer);
        assertTrue(transformer.getSyntheticClasses().containsKey(INTERMEDIARY_HELPER));
        assertEquals(INTERMEDIARY_HELPER, transformer.getMethodRedirects().get(key).owner());

        // The helper must verify and read the dye through the intermediary int getter.
        ClassNode helper = node(transformer.getSyntheticClasses().get(INTERMEDIARY_HELPER));
        for (MethodNode method : helper.methods) {
            new Analyzer<>(new BasicVerifier()).analyze(helper.name, method);
        }
        MethodInsnNode read = lastCall(helper);
        assertEquals(INTERMEDIARY_DYE_COLOR + "." + INTERMEDIARY_NAME + "()I",
                read.owner + "." + read.name + read.desc);

        // On 26.x class_1767 does not exist, so the intermediary helper must stay out.
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        transformer.clearRedirectsForTesting();
        new Fabric_1_20_6_to_1_21().registerRedirects(transformer);
        assertFalse(transformer.getSyntheticClasses().containsKey(INTERMEDIARY_HELPER));
        assertNull(transformer.getMethodRedirects().get(key));
    }

    @Test
    void theHostGateReadsEachHostShape() {
        ClassLoader saved = ClassResourceInspector.offlineHost();
        Map<String, byte[]> shapes = Map.of(
                // 1.20.6: the float array getter and its field.
                "gate/v1206/DyeColor", dyeShape("gate/v1206/DyeColor", "getTextureDiffuseColors", "()[F", "textureDiffuseColors", "[F"),
                // 1.21 to 26.3: the ARGB int getter and its field.
                "gate/v121/DyeColor", dyeShape("gate/v121/DyeColor", NEW_NAME, "()I", "textureDiffuseColor", "I"),
                // 26.4: neither the getter nor the field; the colors live in a table.
                "gate/v264/DyeColor", dyeShape("gate/v264/DyeColor", null, null, null, null),
                // Forge 1.20.1 read in SRG names: nothing matches, as before.
                "gate/srg/DyeColor", dyeShape("gate/srg/DyeColor", "m_41068_", "()[F", "f_41039_", "[F"),
                // A Fabric 1.21 host read in intermediary names, through the intermediary owner and method.
                "gate/intermediary/DyeColor", dyeShape("gate/intermediary/DyeColor", INTERMEDIARY_NAME, "()I", "field_7942", "I"));
        ClassResourceInspector.setOfflineHost(new ClassLoader(null) {
            @Override
            public java.io.InputStream getResourceAsStream(String name) {
                byte[] bytes = shapes.get(name.replace(".class", ""));
                return bytes == null ? null : new java.io.ByteArrayInputStream(bytes);
            }
        });
        try {
            assertFalse(hostUsesArgbColor("gate/v1206/DyeColor", OLD_NAME, NEW_NAME), "1.20.6 still has the float getter");
            assertTrue(hostUsesArgbColor("gate/v121/DyeColor", OLD_NAME, NEW_NAME), "1.21 to 26.3 have the int getter");
            assertTrue(hostUsesArgbColor("gate/v264/DyeColor", OLD_NAME, NEW_NAME), "26.4 keeps the colors in a table");
            assertFalse(hostUsesArgbColor("gate/srg/DyeColor", OLD_NAME, NEW_NAME), "an SRG-named read answers as before");
            assertTrue(hostUsesArgbColor("gate/intermediary/DyeColor", INTERMEDIARY_NAME, INTERMEDIARY_NAME),
                    "an intermediary 1.21 read answers as before");
        } finally {
            ClassResourceInspector.setOfflineHost(saved);
        }
    }

    /** A DyeColor class with a Mojang-named getName only when the shape is Mojang-named, plus one color getter and field. */
    private static byte[] dyeShape(String name, String getter, String getterDesc, String field, String fieldDesc) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, name, null, "java/lang/Object", null);
        boolean mojang = !name.startsWith("gate/srg/") && !name.startsWith("gate/intermediary/");
        cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, mojang ? "getName" : "m_41065_", "()Ljava/lang/String;", null, null).visitEnd();
        if (getter != null) cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, getter, getterDesc, null, null).visitEnd();
        if (field != null) cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, field, fieldDesc, null, null).visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static MethodInsnNode lastCall(byte[] bytes) {
        return lastCall(node(bytes));
    }

    private static MethodInsnNode lastCall(ClassNode node) {
        MethodInsnNode call = null;
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (insn instanceof MethodInsnNode found) call = found;
            }
        }
        assertNotNull(call, "no call in " + node.name);
        return call;
    }

    private static byte[] legacyCaller() {
        return caller(DYE_COLOR, OLD_NAME, OLD_DESC);
    }

    /** A static method that reads a dye's color through the given owner, name and descriptor. */
    private static byte[] caller(String owner, String name, String desc) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "test/DyedLayer", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "tint",
                "(L" + owner + ";)" + desc.substring(2), null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, owner, name, desc, false);
        mv.visitInsn(desc.endsWith("I") ? Opcodes.IRETURN : Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }
}
