/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarInputStream;

/** The names of the fields and methods a mod's own mixins add to their targets, read once per jar. */
final class MixinAddedMembers {

    private static final String MIXIN_DESC = "Lorg/spongepowered/asm/mixin/Mixin;";
    // A member with one of these binds to the target or generates code there; it adds nothing of its own.
    private static final Set<String> BINDING = Set.of("Lorg/spongepowered/asm/mixin/Shadow;",
            "Lorg/spongepowered/asm/mixin/gen/Accessor;", "Lorg/spongepowered/asm/mixin/gen/Invoker;");
    private static final int MAX_REMEMBERED_JARS = 512;
    private static final int MAX_NESTED_DEPTH = 2;
    private static final Map<JarStamp, Set<String>> NAMES = new ConcurrentHashMap<>();
    // Stands for a jar that could not be read, where any name may be added.
    private static final Set<String> UNREADABLE = Set.of("");

    private MixinAddedMembers() {}

    /** Whether a mixin in {@code jar}, or in a jar nested in it, may add a member named {@code name}, ignoring case as Mixin does. */
    static boolean adds(Path jar, String name) {
        // An unknown or unreadable jar may add anything, so the accessor is left for Mixin to bind.
        JarStamp stamp = jar == null ? null : JarStamp.of(jar);
        if (stamp == null) return true;
        if (NAMES.size() > MAX_REMEMBERED_JARS) NAMES.clear();
        Set<String> names = NAMES.computeIfAbsent(stamp, MixinAddedMembers::read);
        return names == UNREADABLE || names.contains(name.toLowerCase(Locale.ROOT));
    }

    private static Set<String> read(JarStamp stamp) {
        Set<String> names = new HashSet<>();
        try (JarFile jar = new JarFile(stamp.path().toFile(), false)) {
            for (JarEntry entry : java.util.Collections.list(jar.entries())) {
                if (!readable(entry.getName())) continue;
                try (InputStream in = jar.getInputStream(entry)) {
                    collect(entry.getName(), in.readAllBytes(), names, 0);
                }
            }
        } catch (IOException | RuntimeException unreadable) {
            return UNREADABLE;
        }
        return Set.copyOf(names);
    }

    // Reads a class entry, or the entries of a nested jar, whose mixins apply in the same game.
    private static void collect(String entryName, byte[] bytes, Set<String> names, int depth) throws IOException {
        if (entryName.endsWith(".class")) {
            addMembers(bytes, names);
        } else if (entryName.endsWith(".jar") && depth < MAX_NESTED_DEPTH) {
            try (JarInputStream nested = new JarInputStream(new ByteArrayInputStream(bytes), false)) {
                for (JarEntry entry = nested.getNextJarEntry(); entry != null; entry = nested.getNextJarEntry()) {
                    if (readable(entry.getName())) collect(entry.getName(), nested.readAllBytes(), names, depth + 1);
                }
            }
        }
    }

    private static boolean readable(String entryName) {
        return entryName.endsWith(".class") || entryName.endsWith(".jar");
    }

    private static void addMembers(byte[] bytes, Set<String> names) {
        ClassNode node = new ClassNode();
        try {
            new ClassReader(bytes).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        } catch (RuntimeException unreadable) {
            return;
        }
        if (!hasAny(node.visibleAnnotations, node.invisibleAnnotations, Set.of(MIXIN_DESC))) return;
        for (FieldNode field : node.fields) {
            if (!hasAny(field.visibleAnnotations, field.invisibleAnnotations, BINDING)) names.add(field.name.toLowerCase(Locale.ROOT));
        }
        for (MethodNode method : node.methods) {
            if (method.name.startsWith("<") || hasAny(method.visibleAnnotations, method.invisibleAnnotations, BINDING)) continue;
            names.add(method.name.toLowerCase(Locale.ROOT));
        }
    }

    private static boolean hasAny(List<AnnotationNode> visible, List<AnnotationNode> invisible, Set<String> descs) {
        for (List<AnnotationNode> list : java.util.Arrays.asList(visible, invisible)) {
            if (list == null) continue;
            for (AnnotationNode annotation : list) if (descs.contains(annotation.desc)) return true;
        }
        return false;
    }

    /** A jar by path, size and modification time, so a file rewritten under the same name is read again. */
    private record JarStamp(Path path, long size, long modified) {
        static JarStamp of(Path jar) {
            try {
                Path absolute = jar.toAbsolutePath().normalize();
                return new JarStamp(absolute, Files.size(absolute), Files.getLastModifiedTime(absolute).toMillis());
            } catch (IOException | RuntimeException unreadable) {
                return null;
            }
        }
    }
}
