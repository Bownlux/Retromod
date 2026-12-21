/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.FuzzyMethodResolver;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Follows a mixin point on a game call that the host replaced with a call of the same shape on another class. */
public final class MixinMovedCallPoints {

    private static final String AT = "Lorg/spongepowered/asm/mixin/injection/At;";
    private static final String DEFINITION = "Lcom/llamalad7/mixinextras/expression/Definition;";

    /** A game method the host removed, and the class whose method of the same name and shape the game calls instead. */
    record Moved(String owner, String name, String desc, String newOwner) {
        String oldTarget() {
            return "L" + owner + ";" + name + desc;
        }

        String newTarget() {
            return "L" + newOwner + ";" + name + desc;
        }
    }

    /**
     * 26.4 removed {@code Mth.clamp}; its float and double callers now call Java's {@code Math.clamp} with the same
     * arguments in the same methods (read in both hosts' bytecode). The int overload and the one long caller (the anvil)
     * moved to {@code Math.clamp(long, int, int)}, a different shape whose handlers would need new parameter types, so a
     * point on either is left alone.
     */
    static final List<Moved> MOVED = List.of(
            new Moved("net/minecraft/util/Mth", "clamp", "(FFF)F", "java/lang/Math"),
            new Moved("net/minecraft/util/Mth", "clamp", "(DDD)D", "java/lang/Math"));

    private MixinMovedCallPoints() {}

    /** Returns the class with every point on a moved call following it, or the same bytes when none applies. */
    public static byte[] apply(byte[] classBytes, FuzzyMethodResolver host) {
        return apply(classBytes, host, null);
    }

    /** As above; when {@code links} finds something the mixin's code would fail to load, the mixin stays as it was. */
    static byte[] apply(byte[] classBytes, FuzzyMethodResolver host, MixinLinkCheck links) {
        if (classBytes == null || host == null || !host.isIndexed()) return classBytes;
        // Only a mixin whose constant pool names a moved call can point at one.
        String text = new String(classBytes, StandardCharsets.ISO_8859_1);
        List<Moved> live = new ArrayList<>();
        for (Moved moved : MOVED) {
            // A host that still has the old method keeps its calls, so nothing moves there.
            if (text.contains(moved.oldTarget()) && host.hasClass(moved.owner()) && !host.hasMethod(moved.owner(), moved.name(), moved.desc())) {
                live.add(moved);
            }
        }
        if (live.isEmpty()) return classBytes;
        ClassNode classNode = new ClassNode();
        new ClassReader(classBytes).accept(classNode, 0);
        boolean changed = false;
        for (MethodNode method : classNode.methods) {
            for (List<AnnotationNode> list : Arrays.asList(method.visibleAnnotations, method.invisibleAnnotations)) {
                if (list == null) continue;
                for (AnnotationNode annotation : list) changed |= follow(annotation, live);
            }
        }
        if (!changed) return classBytes;
        // The followed point wakes its handler, so the mixin's code must link on the host or it stays as it was. The mixin
        // already applies, so a class from another jar loaded on 26.3 too and does not hold the point back.
        if (links != null && links.firstMissingOnHost(classNode) != null) return classBytes;
        // Only annotation values change, so the code and its frames stay as they were.
        ClassWriter writer = new ClassWriter(0);
        classNode.accept(writer);
        return writer.toByteArray();
    }

    /** Rewrites every {@code @At} target and MixinExtras {@code @Definition} method naming a moved call, at any depth. */
    private static boolean follow(AnnotationNode annotation, List<Moved> live) {
        if (annotation.values == null) return false;
        boolean changed = false;
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            String key = String.valueOf(annotation.values.get(i));
            Object value = annotation.values.get(i + 1);
            boolean names = (AT.equals(annotation.desc) && key.equals("target")) || (DEFINITION.equals(annotation.desc) && key.equals("method"));
            if (names && value instanceof String target) {
                String moved = movedTarget(target, live);
                if (moved != null) {
                    annotation.values.set(i + 1, moved);
                    changed = true;
                }
            } else if (value instanceof List<?> items) {
                List<Object> copy = new ArrayList<>(items);
                for (int k = 0; k < copy.size(); k++) {
                    Object item = copy.get(k);
                    if (item instanceof AnnotationNode nested) {
                        changed |= follow(nested, live);
                    } else if (names && item instanceof String target && movedTarget(target, live) != null) {
                        copy.set(k, movedTarget(target, live));
                        changed = true;
                    }
                }
                annotation.values.set(i + 1, copy);
            } else if (value instanceof AnnotationNode nested) {
                changed |= follow(nested, live);
            }
        }
        return changed;
    }

    private static String movedTarget(String target, List<Moved> live) {
        for (Moved moved : live) {
            if (target.equals(moved.oldTarget())) return moved.newTarget();
        }
        return null;
    }
}
