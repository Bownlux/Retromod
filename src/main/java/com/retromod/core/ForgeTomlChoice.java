/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;

/** Which of a jar's two loader metadata files describes its code. */
public final class ForgeTomlChoice {

    public static final String NEOFORGE_TOML = "META-INF/neoforge.mods.toml";
    public static final String FORGE_TOML = "META-INF/mods.toml";
    private static final String FORGE_MOD = "Lnet/minecraftforge/fml/common/Mod;";
    private static final String NEOFORGE_MOD = "Lnet/neoforged/fml/common/Mod;";
    private static final long MAX_CLASS_BYTES = 4L << 20;

    private ForgeTomlChoice() {}

    /** The metadata entry to read, or null when the jar has neither file. */
    public static String metadataEntry(JarFile jar) throws IOException {
        boolean neo = jar.getEntry(NEOFORGE_TOML) != null;
        boolean forge = jar.getEntry(FORGE_TOML) != null;
        if (neo && forge) return scan(jar).forgeOnly() ? FORGE_TOML : NEOFORGE_TOML;
        return neo ? NEOFORGE_TOML : forge ? FORGE_TOML : null;
    }

    /** Whether an extracted jar's {@code neoforge.mods.toml} is a leftover beside Forge metadata. */
    public static boolean hasStaleNeoForgeToml(Path root) throws IOException {
        if (!Files.exists(root.resolve(NEOFORGE_TOML)) || !Files.exists(root.resolve(FORGE_TOML))) return false;
        ModAnnotations found = ModAnnotations.NONE;
        try (Stream<Path> files = Files.walk(root)) {
            Iterable<Path> classes = files.filter(p -> p.toString().endsWith(".class"))::iterator;
            for (Path file : classes) {
                if (Files.size(file) > MAX_CLASS_BYTES) continue;
                found = found.with(Files.readAllBytes(file));
                if (found.neoForge()) break;
            }
        }
        return found.forgeOnly();
    }

    /** Whether any class at the top level of the jar carries NeoForge's {@code @Mod}. */
    public static boolean carriesNeoForgeMod(JarFile jar) throws IOException {
        return scan(jar).neoForge();
    }

    private static ModAnnotations scan(JarFile jar) throws IOException {
        ModAnnotations found = ModAnnotations.NONE;
        Enumeration<JarEntry> entries = jar.entries();
        while (entries.hasMoreElements() && !found.neoForge()) {
            JarEntry entry = entries.nextElement();
            if (!entry.getName().endsWith(".class") || entry.getSize() > MAX_CLASS_BYTES) continue;
            try (InputStream in = jar.getInputStream(entry)) {
                found = found.with(in.readNBytes((int) MAX_CLASS_BYTES));
            }
        }
        return found;
    }

    /** Which loaders' {@code @Mod} the classes read so far carry. */
    private record ModAnnotations(boolean forge, boolean neoForge) {
        static final ModAnnotations NONE = new ModAnnotations(false, false);

        ModAnnotations with(byte[] classBytes) {
            String constants = new String(classBytes, StandardCharsets.ISO_8859_1);
            return new ModAnnotations(forge || constants.contains(FORGE_MOD),
                    neoForge || constants.contains(NEOFORGE_MOD));
        }

        // MCreator left a neoforge.mods.toml from an earlier NeoForge export in Forge 1.20.1 jars (#330), and only
        // the code tells it apart: Forge's @Mod and no NeoForge one. A jar built for both loaders, such as
        // Collective, carries both annotations in any class order, and its neoforge.mods.toml is the real one.
        // A jar with both tomls and only Forge's @Mod, such as From The Fog, reads as Forge too.
        boolean forgeOnly() {
            return forge && !neoForge;
        }
    }
}
