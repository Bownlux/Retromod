/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;

/** Sends calls a mod makes through {@code DefaultedRegistry} to {@code Registry}, where 1.20.5 made a registry plain. */
public final class LegacyDefaultedRegistryCalls {

    /** The registry types and the built-in potion registry, which 1.20.5 turned from defaulted to plain. */
    public record Names(String defaulted, String registry, String builtIns, String potions) {}

    public static final Names MOJANG = new Names("net/minecraft/core/DefaultedRegistry", "net/minecraft/core/Registry",
            "net/minecraft/core/registries/BuiltInRegistries", "POTION");
    public static final Names INTERMEDIARY = new Names("net/minecraft/class_7922", "net/minecraft/class_2378",
            "net/minecraft/class_7923", "field_41179");

    /** Iterable's methods, which every registry has and the host jar does not hold. */
    private static final String[][] ITERABLE = {
            {"iterator", "()Ljava/util/Iterator;"}, {"forEach", "(Ljava/util/function/Consumer;)V"},
            {"spliterator", "()Ljava/util/Spliterator;"}};

    private LegacyDefaultedRegistryCalls() {}

    /** Registers the calls where the host's potion registry is a plain registry; with no host to read, nothing changes. */
    public static void register(RetromodTransformer transformer, Names names) {
        ClassNode builtIns = ClassResourceInspector.read(names.builtIns());
        if (builtIns == null || !hasField(builtIns, names.potions(), "L" + names.registry() + ";")) return;
        // A read of such a registry now yields a plain Registry, so a call through the old static type would throw
        // IncompatibleClassChangeError. Registry declares the same method, and dispatch picks the same implementation.
        for (String member : registryMethods(names.registry())) {
            int paren = member.indexOf('(');
            String name = member.substring(0, paren);
            String desc = member.substring(paren);
            transformer.registerMethodRedirect(names.defaulted(), name, desc, names.registry(), name, desc);
        }
    }

    /** Every instance method of the registry interface and the interfaces it extends, as name plus descriptor. */
    static Set<String> registryMethods(String registry) {
        Set<String> methods = new LinkedHashSet<>();
        Set<String> seen = new HashSet<>();
        Deque<String> types = new ArrayDeque<>();
        types.add(registry);
        while (!types.isEmpty()) {
            String type = types.poll();
            ClassNode node = seen.add(type) ? ClassResourceInspector.read(type) : null;
            if (node == null) continue;
            for (MethodNode method : node.methods) {
                if ((method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) == 0 && !method.name.startsWith("<")) {
                    methods.add(method.name + method.desc);
                }
            }
            types.addAll(node.interfaces);
        }
        for (String[] method : ITERABLE) methods.add(method[0] + method[1]);
        return methods;
    }

    private static boolean hasField(ClassNode owner, String name, String desc) {
        for (FieldNode field : owner.fields) {
            if (field.name.equals(name) && field.desc.equals(desc)) return true;
        }
        return false;
    }
}
