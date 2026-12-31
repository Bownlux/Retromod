/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import com.retromod.mapping.IntermediaryToMojangMapper;
import com.retromod.util.ZipSecurity;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Updates Fabric access wideners for hosts that use Mojang names. Fabric reads
 * these files before mod construction, so a stale intermediary namespace can
 * prevent the mod from loading at all.
 */
public final class AccessWidenerRemapper {

    private static final String FABRIC_METADATA = "fabric.mod.json";
    private static final long MAX_METADATA_BYTES = 2L * 1024 * 1024;

    private AccessWidenerRemapper() {}

    /**
     * Whether an entry is an access widener or class tweaker: a file with the usual extension, or
     * one the metadata declares, since Fabric applies a declared file under any name (Lithostitched
     * and Yet Another Config Lib ship theirs as {@code .ct}).
     */
    public static boolean isWidener(String entryName, Set<String> declared) {
        String lower = entryName.toLowerCase(Locale.ROOT);
        return lower.endsWith(".accesswidener") || lower.endsWith(".classtweaker") || declared.contains(entryName);
    }

    /** The files a fabric.mod.json declares as wideners or tweakers; none when it is missing or unreadable. */
    public static Set<String> declaredWideners(byte[] fabricModJson) {
        if (fabricModJson == null) return Set.of();
        return Set.copyOf(FabricModTransformer.declaredTweakers(
                new String(fabricModJson, StandardCharsets.UTF_8)));
    }

    /** The wideners declared by the fabric.mod.json in an extracted mod folder. */
    public static Set<String> declaredWideners(Path modFolder) {
        Path metadata = modFolder.resolve(FABRIC_METADATA);
        try {
            if (!Files.isRegularFile(metadata) || Files.size(metadata) > MAX_METADATA_BYTES) return Set.of();
            return declaredWideners(Files.readAllBytes(metadata));
        } catch (IOException e) {
            return Set.of();
        }
    }

    /** The wideners declared by the fabric.mod.json inside a jar held in memory. */
    public static Set<String> declaredWidenersInJar(byte[] jarData) {
        try (ZipInputStream input = new ZipInputStream(new ByteArrayInputStream(jarData))) {
            ZipEntry entry;
            while ((entry = input.getNextEntry()) != null) {
                if (FABRIC_METADATA.equals(entry.getName())) {
                    return declaredWideners(ZipSecurity.safeReadAllBytes(input, MAX_METADATA_BYTES));
                }
            }
        } catch (IOException | RuntimeException e) {
            // A jar that cannot be read keeps the extension rule alone.
        }
        return Set.of();
    }

    /** A constructor entry names the constructor the host has once a registered constructor change applies to it. */
    static String constructorEntry(String line, java.util.function.BinaryOperator<String> constructorDescriptor) {
        // The entry reads "<access> method <owner> <init> <descriptor>", separated by whitespace, maybe with a comment.
        int hash = line.indexOf('#');
        String entry = hash < 0 ? line : line.substring(0, hash);
        String comment = hash < 0 ? "" : " " + line.substring(hash);
        String[] parts = entry.trim().split("\\s+");
        if (parts.length != 5 || !parts[1].equals("method") || !parts[3].equals("<init>")) return line;
        String descriptor = constructorDescriptor.apply(parts[2], parts[4]);
        if (descriptor.equals(parts[4])) return line;
        return String.join("\t", parts[0], parts[1], parts[2], parts[3], descriptor) + comment;
    }

    /** Remaps intermediary content to official, then moves official entries to the names this host's shims give them. */
    public static String remapToOfficial(String content, IntermediaryToMojangMapper mapper) {
        try {
            if (content == null) return null;
            String official = content.contains("intermediary") ? intermediaryToOfficial(content, mapper) : content;
            return moveToHost(official, RetromodTransformer.getInstance());
        } catch (Throwable t) {
            return content;
        }
    }

    /** Remaps intermediary content and leaves every other namespace unchanged. */
    private static String intermediaryToOfficial(String content, IntermediaryToMojangMapper mapper) {
        try {
            String[] lines = content.split("\n", -1);
            StringBuilder patched = new StringBuilder(content.length() + 16);
            for (int i = 0; i < lines.length; i++) {
                String line = lines[i].trim();
                String out;
                if (i == 0) {
                    // The header declares the namespace Fabric should expect below.
                    out = line.replace("intermediary", "official");
                } else if (line.isEmpty() || line.startsWith("#")) {
                    out = line;
                } else {
                    out = constructorEntry(mapper.remapString(line), RetromodTransformer.getInstance()::constructorDescriptorFor);
                }
                patched.append(out);
                if (i < lines.length - 1) patched.append("\n");
            }
            return patched.toString();
        } catch (Throwable t) {
            return content;
        }
    }

    /** Moves each official entry to the names the registered shims give its class, field or method. */
    static String moveToHost(String content, RetromodTransformer transformer) {
        // Fabric skips an entry on a name the host lacks, so an entry on a renamed class or member would open nothing.
        String[] lines = content.split("\n", -1);
        if (lines.length == 0 || !lines[0].contains("official")) return content;
        boolean changed = false;
        for (int i = 1; i < lines.length; i++) {
            String moved = moveEntry(lines[i], transformer);
            if (!moved.equals(lines[i])) {
                lines[i] = moved;
                changed = true;
            }
        }
        return changed ? String.join("\n", lines) : content;
    }

    /** One entry under the host's names, or the line unchanged when nothing in it moved. */
    private static String moveEntry(String line, RetromodTransformer transformer) {
        int hash = line.indexOf('#');
        String entry = hash < 0 ? line : line.substring(0, hash);
        String comment = hash < 0 ? "" : " " + line.substring(hash);
        String[] parts = entry.trim().split("\\s+");
        if (parts.length < 3) return line;
        String[] moved = parts.clone();
        if (parts[0].endsWith("inject-interface")) {
            moved[1] = hostClass(parts[1], transformer);
        } else if (parts[1].equals("class") && parts.length == 3) {
            moved[2] = hostClass(parts[2], transformer);
        } else if ((parts[1].equals("field") || parts[1].equals("method")) && parts.length == 5) {
            // The member's name is looked up under its old owner and descriptor, as a mixin selector's is.
            moved[3] = parts[1].equals("field") ? transformer.remapQualifiedFieldName(parts[2], parts[3], parts[4])
                    : transformer.remapQualifiedMethodName(parts[2], parts[3], parts[4]);
            moved[2] = hostClass(parts[2], transformer);
            moved[4] = hostDescriptor(parts[4], transformer);
        } else {
            return line;
        }
        return java.util.Arrays.equals(parts, moved) ? line : String.join("\t", moved) + comment;
    }

    /** The host name a class moves to, or the name itself; a move to a Retromod stand-in is not the host's to open. */
    private static String hostClass(String name, RetromodTransformer transformer) {
        String moved = name;
        // A class can move more than once, as through 26.2 and then 26.3.
        for (int hop = 0; hop < 8; hop++) {
            String next = transformer.classRedirectForCurrentMod(moved);
            if (next == null || next.equals(moved)) break;
            moved = next;
        }
        boolean minecraft = moved.startsWith("net/minecraft/") || moved.startsWith("com/mojang/");
        return minecraft ? moved : name;
    }

    /** A descriptor with each class it names under its host name. */
    private static String hostDescriptor(String descriptor, RetromodTransformer transformer) {
        StringBuilder out = new StringBuilder(descriptor.length());
        int i = 0;
        while (i < descriptor.length()) {
            int start = descriptor.indexOf('L', i);
            int end = start < 0 ? -1 : descriptor.indexOf(';', start);
            if (start < 0 || end < 0) {
                out.append(descriptor, i, descriptor.length());
                break;
            }
            out.append(descriptor, i, start + 1).append(hostClass(descriptor.substring(start + 1, end), transformer)).append(';');
            i = end + 1;
        }
        return out.toString();
    }
}
