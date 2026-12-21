/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

import java.lang.reflect.Constructor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A final host base the mod's own access widener or transformer opens is not reported as one the mod cannot extend. */
class FinalBaseOpenedByModTest {

    private static final String BUILDER = "net/minecraft/world/level/biome/OverworldBiomeBuilder";
    // The intermediary name the game's older shims move to it, which an old Fabric widener would name.
    private static final String INTERMEDIARY_BUILDER = "net/minecraft/class_6554";
    private static final String MOD_CLASS = "terrablender/api/TerrablenderOverworldBiomeBuilder";

    private final String savedHost = RetromodVersion.TARGET_MC_VERSION;
    private RetromodTransformer transformer;

    @TempDir
    Path dir;

    @BeforeEach
    void onHost264() throws Exception {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        Constructor<RetromodTransformer> constructor = RetromodTransformer.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        transformer = constructor.newInstance();
        transformer.initFuzzyResolver(hostJar());
        transformer.registerClassRedirect(INTERMEDIARY_BUILDER, BUILDER);
    }

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedHost;
    }

    @Test
    @DisplayName("A subclass of a final base is reported when the mod opens nothing")
    void finalBaseIsReported() {
        transformer.setJarOpenedFinals(Set.of());
        transformer.transformClass(subclass(), MOD_CLASS);
        assertTrue(transformer.reportedUnusableBase(BUILDER));
    }

    @Test
    @DisplayName("TerraBlender's widener or transformer makes the final OverworldBiomeBuilder extendable, so nothing is reported")
    void baseTheModOpensIsNotReported() {
        transformer.setJarOpenedFinals(Set.of(BUILDER));
        transformer.transformClass(subclass(), MOD_CLASS);
        assertFalse(transformer.reportedUnusableBase(BUILDER));
    }

    @Test
    @DisplayName("A widener that names the base by a name a class move took to it opens it too")
    void baseOpenedUnderItsOldNameIsNotReported() {
        transformer.setJarOpenedFinals(Set.of(INTERMEDIARY_BUILDER));
        transformer.transformClass(subclass(), MOD_CLASS);
        assertFalse(transformer.reportedUnusableBase(BUILDER));
    }

    private Path hostJar() throws Exception {
        Path jar = dir.resolve("host.jar");
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, BUILDER, null, "java/lang/Object", null);
        writer.visitEnd();
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            out.putNextEntry(new JarEntry(BUILDER + ".class"));
            out.write(writer.toByteArray());
            out.closeEntry();
        }
        return jar;
    }

    private static byte[] subclass() {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, MOD_CLASS, null, BUILDER, null);
        writer.visitEnd();
        return writer.toByteArray();
    }
}
