/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.cli;

import com.retromod.core.ModVersionDetector;
import com.retromod.core.ReleaseNameJars;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.loaderapi.CliHarness;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarFile;

import static com.retromod.core.ReleaseNameJars.GONE_METHOD;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A 26.2 Fabric build declaring {@code >=26.2 <27} is batched for 26.4 from 26.2, so its 26.2 to 26.3 steps still run. */
class OlderFabricBoundBatch264Test {

    /** A class only 26.2 has: 26.3 moved it to renderpearl. */
    private static final String GPU_BUFFER = "com/mojang/blaze3d/buffers/GpuBuffer";
    /** A class 26.2 had, 26.3 moved and 26.4 moved back, so 26.4's names table lists it as new. */
    private static final String VERTEX_FORMAT = "com/mojang/blaze3d/vertex/VertexFormat";
    private static final String MAIN = "demo/Main";

    @AfterEach
    void clearShims() {
        // The batch registers every 26.4 shim on the shared transformer; later tests start from a clean one.
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("a 26.2 build naming a 26.2-only class and a member 26.4 removed keeps its 26.2 to 26.3 steps")
    void buildNamingOnly262ClassesIsTranslatedFrom262(@TempDir Path dir) throws Exception {
        ClassNode translated = batch(dir, List.of(GPU_BUFFER));

        assertFalse(castTypes(translated).contains(GPU_BUFFER), "GpuBuffer moves to its 26.3 package");
        assertFalse(calls(translated).contains(GONE_METHOD), "Commands.getDispatcher() gets its 26.4 bridge");
    }

    @Test
    @DisplayName("a 26.2 build that also names blaze3d's VertexFormat is still translated, not taken for a 26.4 build")
    void buildNamingReturnedClassIsStillTranslated(@TempDir Path dir) throws Exception {
        ClassNode translated = batch(dir, List.of(GPU_BUFFER, VERTEX_FORMAT));

        assertFalse(castTypes(translated).contains(GPU_BUFFER), "the jar is translated at all");
        assertFalse(calls(translated).contains(GONE_METHOD), "Commands.getDispatcher() gets its 26.4 bridge");
    }

    private static ClassNode batch(Path dir, List<String> castTypes) throws Exception {
        Path input = Files.createDirectories(dir.resolve("in"));
        Path jar = ReleaseNameJars.fabricMod(input.resolve("render262.jar"), "\">=26.2 <27\"",
                Map.of(MAIN, ReleaseNameJars.classUsing(MAIN, castTypes, List.of(GONE_METHOD))));
        assertEquals("26.2", detectOn264(jar), "the detector keeps the declared 26.2");

        Path output = dir.resolve("out");
        CliHarness.batch(input, output, "26.4");

        Path translated = output.resolve("render262.jar");
        assertTrue(Files.isRegularFile(translated), "the batch writes the translated jar");
        try (JarFile file = new JarFile(translated.toFile())) {
            ClassNode node = new ClassNode();
            new ClassReader(file.getInputStream(file.getEntry(MAIN + ".class")).readAllBytes()).accept(node, 0);
            return node;
        }
    }

    private static String detectOn264(Path jar) throws Exception {
        String saved = RetromodVersion.TARGET_MC_VERSION;
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        try {
            return new ModVersionDetector().detectVersion(jar).targetMcVersion();
        } finally {
            RetromodVersion.TARGET_MC_VERSION = saved;
        }
    }

    private static Set<String> castTypes(ClassNode node) {
        Set<String> types = new HashSet<>();
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof TypeInsnNode cast) types.add(cast.desc);
            }
        }
        return types;
    }

    private static Set<String> calls(ClassNode node) {
        Set<String> calls = new HashSet<>();
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call) calls.add(call.owner + " " + call.name + " " + call.desc);
            }
        }
        return calls;
    }
}
