/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static com.retromod.shim.neoforge.LegacyNeoForgePipelines264.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** NeoForge 26.3's pipeline precompile calls are answered on 26.4, where pipelines compile on first use. */
class LegacyNeoForgePipelines264Test {

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        transformer.clearRedirectsForTesting();
    }

    @Test
    void oldCallsGoToTheHelperOn264() {
        register(transformer, name -> name.equals(EVENT) ? event("registerStaticPipeline") : null);
        byte[] mod = caller();
        ClassNode out = node(transformer.transformClass(mod, "mod/Pipelines.class"));
        List<String> calls = new ArrayList<>();
        for (MethodNode method : out.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call && call.owner.equals(HELPER)) calls.add(call.name + call.desc);
            }
        }
        assertEquals(List.of("registerPipeline(L" + EVENT + ";" + PIPELINE + ")V",
                "registerOptionalPipeline(L" + EVENT + ";" + PIPELINE + ")V",
                "registerOitPipelineSet(L" + EVENT + ";" + OIT_SET + ")V"), calls,
                "each old call, under either pipeline class, reaches the helper with the 26.4 pipeline class");
        ClassNode helper = node(transformer.getSyntheticClasses().get(HELPER));
        assertEquals(3, helper.methods.size(), "one helper method per old call");
    }

    @Test
    void aHostWithTheOldCallsKeepsThem() {
        register(transformer, name -> name.equals(EVENT) ? event("registerPipeline") : null);
        assertNull(transformer.getSyntheticClasses().get(HELPER), "NeoForge 26.3 keeps registerPipeline");
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        register(transformer, name -> null);
        assertNull(transformer.getSyntheticClasses().get(HELPER), "an offline 26.3 target");
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        register(transformer, name -> null);
        assertNotNull(transformer.getSyntheticClasses().get(HELPER), "an offline 26.4 target");
    }

    @Test
    void realNeoForgeJars() throws Exception {
        Path work = Path.of(System.getProperty("user.home"), "Development/Minecraft/RetroMod/.retromod-work/issuetest/v264");
        Path neo263 = work.resolve("h263neo/neoforge-26.3.0.43-beta-universal.jar");
        Path neo264 = work.resolve("h264neo/neoforge-26.4.0.0-beta-universal.jar");
        Assumptions.assumeTrue(Files.isRegularFile(neo263) && Files.isRegularFile(neo264), "no NeoForge host jars");
        assertFalse(hostLacksOldCalls(read(neo263)), "NeoForge 26.3 has registerPipeline");
        assertTrue(hostLacksOldCalls(read(neo264)), "NeoForge 26.4 dropped it");
    }

    // ---- helpers ----

    private static ClassNode read(Path jar) throws Exception {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            ZipEntry entry = zip.getEntry(EVENT + ".class");
            try (InputStream in = zip.getInputStream(entry)) {
                return node(in.readAllBytes());
            }
        }
    }

    private static ClassNode event(String method) {
        ClassNode node = new ClassNode();
        node.name = EVENT;
        node.methods.add(new MethodNode(ACC_PUBLIC, method, "()V", null, null));
        return node;
    }

    // A 26.3 mod's pipeline setup: one call under 26.3's pipeline class, one under 26.4's, and the OIT set.
    private static byte[] caller() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V21, ACC_PUBLIC | ACC_SUPER, "mod/Pipelines", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "onPipelines", "(L" + EVENT + ";)V", null, null);
        mv.visitCode();
        for (String[] call : new String[][] {
            {"registerPipeline", OLD_PIPELINE}, {"registerOptionalPipeline", PIPELINE}, {"registerOitPipelineSet", OIT_SET},
        }) {
            mv.visitVarInsn(ALOAD, 0);
            mv.visitInsn(ACONST_NULL);
            mv.visitMethodInsn(INVOKEVIRTUAL, EVENT, call[0], "(" + call[1] + ")V", false);
        }
        mv.visitInsn(RETURN);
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
