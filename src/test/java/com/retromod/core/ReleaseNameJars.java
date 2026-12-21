/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

/** Mod jars whose classes name chosen Minecraft classes and members, for the release evidence tests. */
public final class ReleaseNameJars {

    /** A class 26.3 had and 26.4 does not. */
    public static final String GONE_CLASS = "net/minecraft/client/renderer/RenderPipelines";
    /** A method 26.3 had and 26.4 does not, on a class both have. */
    public static final String GONE_METHOD = "net/minecraft/commands/Commands getDispatcher ()Lcom/mojang/brigadier/CommandDispatcher;";
    /** A class 26.4 added. */
    public static final String NEW_CLASS = "net/minecraft/client/gui/GuiPipeline";
    /** A class both releases have. */
    public static final String SHARED_CLASS = "net/minecraft/world/item/Item";

    private ReleaseNameJars() {}

    /**
     * A class named {@code name} whose constant pool names each of {@code names}: a class name, or
     * {@code "owner name descriptor"} for a method or field.
     */
    public static byte[] classNaming(String name, String... names) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
        for (String key : names) {
            String[] parts = key.split(" ");
            if (parts.length == 1) {
                writer.newClass(key);
            } else if (parts[2].startsWith("(")) {
                writer.newMethod(parts[0], parts[1], parts[2], false);
            } else {
                writer.newField(parts[0], parts[1], parts[2]);
            }
        }
        writer.visitEnd();
        return writer.toByteArray();
    }

    /** A class whose method casts to each of {@code types} and calls each {@code "owner name descriptor"} getter. */
    public static byte[] classUsing(String name, List<String> types, List<String> getters) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
        MethodVisitor method = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "run",
                "(Ljava/lang/Object;)V", null, null);
        method.visitCode();
        for (String type : types) {
            method.visitVarInsn(Opcodes.ALOAD, 0);
            method.visitTypeInsn(Opcodes.CHECKCAST, type);
            method.visitInsn(Opcodes.POP);
        }
        for (String getter : getters) {
            String[] parts = getter.split(" ");
            method.visitVarInsn(Opcodes.ALOAD, 0);
            method.visitTypeInsn(Opcodes.CHECKCAST, parts[0]);
            method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, parts[0], parts[1], parts[2], false);
            method.visitInsn(Opcodes.POP);
        }
        method.visitInsn(Opcodes.RETURN);
        method.visitMaxs(0, 0);
        method.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    /** A class whose only mention of {@code type} is the descriptor of its own field. */
    public static byte[] classWithFieldOf(String name, String type) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
        writer.visitField(Opcodes.ACC_PRIVATE, "pipeline", "L" + type + ";", null, null).visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    /** A NeoForge mod declaring {@code minecraftRange}, with the given classes. */
    public static Path neoForgeMod(Path file, String minecraftRange, Map<String, byte[]> classes) throws IOException {
        return neoForgeMod(file, "testmod", minecraftRange, classes);
    }

    /** A NeoForge mod with its own id, for a mods folder holding several. */
    public static Path neoForgeMod(Path file, String modId, String minecraftRange, Map<String, byte[]> classes)
            throws IOException {
        String toml = "modLoader=\"javafml\"\nloaderVersion=\"[1,)\"\nlicense=\"MIT\"\n"
                + "[[mods]]\nmodId=\"" + modId + "\"\nversion=\"1.0.0\"\n"
                + "[[dependencies." + modId + "]]\nmodId=\"neoforge\"\ntype=\"required\"\nversionRange=\"[26.3,)\"\n"
                + "[[dependencies." + modId + "]]\nmodId=\"minecraft\"\ntype=\"required\"\nversionRange=\""
                + minecraftRange + "\"\n";
        return jar(file, "META-INF/neoforge.mods.toml", toml, classes);
    }

    /** A Fabric mod whose minecraft dependency is {@code minecraftJson}, a JSON string or list. */
    public static Path fabricMod(Path file, String minecraftJson, Map<String, byte[]> classes) throws IOException {
        String json = "{\"schemaVersion\":1,\"id\":\"testmod\",\"version\":\"1.0.0\",\"depends\":{\"minecraft\":"
                + minecraftJson + "}}";
        return jar(file, "fabric.mod.json", json, classes);
    }

    /** One class entry per name, from {@code classNaming}. */
    public static Map<String, byte[]> classes(Map<String, String[]> namesByClass) {
        Map<String, byte[]> classes = new LinkedHashMap<>();
        namesByClass.forEach((name, names) -> classes.put(name, classNaming(name, names)));
        return classes;
    }

    private static Path jar(Path file, String metadataName, String metadata, Map<String, byte[]> classes)
            throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        try (OutputStream out = Files.newOutputStream(file); JarOutputStream jar = new JarOutputStream(out)) {
            jar.putNextEntry(new JarEntry(metadataName));
            jar.write(metadata.getBytes(StandardCharsets.UTF_8));
            jar.closeEntry();
            for (Map.Entry<String, byte[]> entry : classes.entrySet()) {
                jar.putNextEntry(new JarEntry(entry.getKey() + ".class"));
                jar.write(entry.getValue());
                jar.closeEntry();
            }
        }
        return file;
    }
}
