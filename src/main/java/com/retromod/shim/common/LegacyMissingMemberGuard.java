/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Guards an old mod's client drawing, screen and client event methods that name a game member the host lacks: the method
 * skips itself after the first failure and logs once, instead of stopping the game.
 */
public final class LegacyMissingMemberGuard {

    public static final String FLAG = "legacy-missing-member-guard";
    /** Packages whose classes come from the game or its loader, so a member missing there is missing for good. */
    static final List<String> HOST_PACKAGES = List.of("net/minecraft/", "com/mojang/blaze3d/", "com/mojang/math/",
            "net/neoforged/", "net/minecraftforge/");
    /** Packages of client-only types: a class built on one, or a method that takes one, is drawing or screen code. */
    static final List<String> CLIENT_PACKAGES = List.of("net/minecraft/client/", "com/mojang/blaze3d/",
            "net/neoforged/neoforge/client/", "net/minecraftforge/client/");
    // A class every host has, which tells a readable host from an offline translation with none.
    private static final String ANCHOR = "net/minecraft/world/entity/Entity";
    private static final int MAX_SUPERCLASSES = 16;

    /** Where classes are read from: the host, the jar being translated, and the classes Retromod adds to it. */
    record Lookup(Function<String, ClassNode> host, Function<String, ClassNode> jar, Predicate<String> added) {}

    private LegacyMissingMemberGuard() {}

    public static void register(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, LegacyDrawGuard.SKIPS);
        t.enablePostProcess(FLAG);
    }

    /** Wraps each qualifying method of one translated class, reading the running host and the current jar. */
    public static byte[] apply(byte[] bytes, Predicate<String> added) {
        return apply(bytes, new Lookup(ClassResourceInspector::read, RetromodTransformer::readCurrentJarClassShapeForAdapter, added));
    }

    static byte[] apply(byte[] bytes, Lookup lookup) {
        if (bytes == null) return null;
        // With no host to read, every member would look missing, so nothing is guarded.
        if (lookup.host().apply(ANCHOR) == null) return bytes;
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        if (node.name.startsWith("com/retromod/") || (node.access & Opcodes.ACC_INTERFACE) != 0
                || (node.version & 0xFFFF) < Opcodes.V1_7) {
            return bytes;
        }
        Resolver resolver = new Resolver(lookup);
        boolean clientClass = resolver.clientClass(node);
        boolean changed = false;
        // A method the pose stack GUI bridge calls already falls back to the host's own when it fails.
        java.util.Set<String> bridged = com.retromod.shim.forge.LegacyPoseGraphicsAdapter.bridgedOldMethods(node);
        for (MethodNode method : node.methods) {
            if (bridged.contains(method.name + method.desc)) continue;
            if (!candidate(method) || !(clientClass || takesClientType(method)) || !resolver.namesMissing(method)) continue;
            LegacyDrawGuard.wrap(node, method);
            changed = true;
        }
        if (!changed) return bytes;
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    /** A void method with code that no guard wrapped yet. */
    private static boolean candidate(MethodNode method) {
        if (method.name.startsWith("<") || (method.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0
                || Type.getReturnType(method.desc).getSort() != Type.VOID) {
            return false;
        }
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(LegacyDrawGuard.SKIPS)) return false;
        }
        return true;
    }

    private static boolean takesClientType(MethodNode method) {
        for (Type argument : Type.getArgumentTypes(method.desc)) {
            if (argument.getSort() == Type.OBJECT && isClient(argument.getInternalName())) return true;
        }
        return false;
    }

    static boolean isClient(String name) {
        return CLIENT_PACKAGES.stream().anyMatch(name::startsWith);
    }

    static boolean isHost(String name) {
        return HOST_PACKAGES.stream().anyMatch(name::startsWith);
    }

    /** Answers class and member questions for one class, remembering each class it reads. */
    private static final class Resolver {
        private final Lookup lookup;
        private final Map<String, Optional<ClassNode>> read = new HashMap<>();

        Resolver(Lookup lookup) {
            this.lookup = lookup;
        }

        /** A mixin into a client class, or a class whose superclasses reach one. */
        boolean clientClass(ClassNode node) {
            String target = mixinTarget(node);
            if (target != null) return isClient(target);
            String superName = node.superName;
            for (int depth = 0; superName != null && depth < MAX_SUPERCLASSES; depth++) {
                if (isClient(superName)) return true;
                ClassNode parent = classNode(superName);
                superName = parent == null ? null : parent.superName;
            }
            return false;
        }

        /** Whether the method calls, reads or makes something the host lacks. */
        boolean namesMissing(MethodNode method) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call && missingMember(call.owner, call.name, call.desc, false)) return true;
                if (insn instanceof FieldInsnNode field && missingMember(field.owner, field.name, field.desc, true)) return true;
                if (insn instanceof TypeInsnNode type && missingClass(element(type.desc))) return true;
            }
            return false;
        }

        private boolean missingClass(String name) {
            return isHost(name) && !lookup.added().test(name) && classNode(name) == null;
        }

        /** A member of a host class, or one a jar class inherits from the host, that no class on the way declares. */
        private boolean missingMember(String owner, String name, String desc, boolean field) {
            owner = element(owner);
            if (owner.length() <= 1) return false;
            ArrayDeque<String> pending = new ArrayDeque<>(List.of(owner));
            Set<String> seen = new HashSet<>();
            boolean reachedHost = isHost(owner);
            while (!pending.isEmpty()) {
                String current = pending.poll();
                if (!seen.add(current)) continue;
                // A class Retromod adds to the mod, such as a stand-in under an old Forge name, is never missing.
                if (lookup.added().test(current)) return false;
                ClassNode node = classNode(current);
                // A class that cannot be read proves nothing, unless it is the host class the call names.
                if (node == null) {
                    if (current.equals(owner) && isHost(owner)) return true;
                    if (!isHost(current)) return false;
                    continue;
                }
                if (declares(node, name, desc, field)) return false;
                // Constructors are not inherited.
                if (name.equals("<init>")) return reachedHost;
                reachedHost |= isHost(current);
                if (node.superName != null) pending.add(node.superName);
                pending.addAll(node.interfaces);
            }
            return reachedHost;
        }

        private ClassNode classNode(String name) {
            return read.computeIfAbsent(name, key -> Optional.ofNullable(readClass(key))).orElse(null);
        }

        private ClassNode readClass(String name) {
            ClassNode jar = lookup.jar().apply(name);
            if (jar != null) return jar;
            if (name.startsWith("java/")) return jdk(name);
            return lookup.host().apply(name);
        }
    }

    private static boolean declares(ClassNode node, String name, String desc, boolean field) {
        if (field) {
            for (FieldNode member : node.fields) {
                if (member.name.equals(name) && member.desc.equals(desc)) return true;
            }
            return false;
        }
        for (MethodNode member : node.methods) {
            if (member.name.equals(name) && member.desc.equals(desc)) return true;
        }
        return false;
    }

    private static ClassNode jdk(String name) {
        try (InputStream in = Object.class.getModule().getResourceAsStream(name + ".class")) {
            if (in == null) return null;
            ClassNode node = new ClassNode();
            new ClassReader(in.readAllBytes()).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return node;
        } catch (IOException unreadable) {
            return null;
        }
    }

    private static String mixinTarget(ClassNode node) {
        if (node.invisibleAnnotations == null) return null;
        for (AnnotationNode annotation : node.invisibleAnnotations) {
            if (!annotation.desc.equals("Lorg/spongepowered/asm/mixin/Mixin;") || annotation.values == null) continue;
            for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
                if (annotation.values.get(i + 1) instanceof List<?> targets && !targets.isEmpty()) {
                    Object first = targets.get(0);
                    if (first instanceof Type type) return type.getInternalName();
                    if (first instanceof String text) return text.replace('.', '/');
                }
            }
        }
        return null;
    }

    private static String element(String type) {
        String name = type;
        while (name.startsWith("[")) name = name.substring(1);
        if (name.startsWith("L") && name.endsWith(";")) name = name.substring(1, name.length() - 1);
        return name;
    }
}
