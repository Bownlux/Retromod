/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.objectweb.asm.Opcodes.ACC_ABSTRACT;
import static org.objectweb.asm.Opcodes.ACC_PUBLIC;
import static org.objectweb.asm.Opcodes.V21;

/** Offline, a frame join of two host library types reads the host jars, as Open Parties and Claims' builder join needs. */
class CommonSuperOfflineHostTest {

    // Stand-ins for brigadier's builders, which are in the host jars but neither in the Minecraft index nor on the CLI's path.
    private static final String BUILDER = "hostlib/builder/ArgumentBuilder";
    private static final String REQUIRED = "hostlib/builder/RequiredArgumentBuilder";
    private static final String LITERAL = "hostlib/builder/LiteralArgumentBuilder";

    @TempDir Path dir;

    @AfterEach
    void clearHost() {
        ClassResourceInspector.setOfflineHost(null);
    }

    @Test
    @DisplayName("Two host library builders meet at their shared base when the CLI was given the host jars")
    void joinsThroughTheHostJars() throws IOException {
        RetromodTransformer.getInstance();
        ClassResourceInspector.setOfflineHost(new URLClassLoader(new URL[] {hostJar().toUri().toURL()}, null));
        assertEquals(BUILDER, RetromodTransformer.resolveCommonSuperClass(LITERAL, REQUIRED));
        assertEquals(BUILDER, RetromodTransformer.resolveCommonSuperClass(REQUIRED, BUILDER));
    }

    @Test
    @DisplayName("Without host jars the join stays the conservative Object, as in the game, whose loader answers it first")
    void withoutHostJarsTheJoinIsObject() {
        RetromodTransformer.getInstance();
        assertEquals("java/lang/Object", RetromodTransformer.resolveCommonSuperClass(LITERAL, REQUIRED));
    }

    private Path hostJar() throws IOException {
        Path jar = dir.resolve("host.jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            put(out, BUILDER, "java/lang/Object", ACC_PUBLIC | ACC_ABSTRACT);
            put(out, REQUIRED, BUILDER, ACC_PUBLIC);
            put(out, LITERAL, BUILDER, ACC_PUBLIC);
        }
        return jar;
    }

    private static void put(JarOutputStream out, String name, String superName, int access) throws IOException {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(V21, access, name, null, superName, null);
        cw.visitEnd();
        out.putNextEntry(new JarEntry(name + ".class"));
        out.write(cw.toByteArray());
        out.closeEntry();
    }
}
