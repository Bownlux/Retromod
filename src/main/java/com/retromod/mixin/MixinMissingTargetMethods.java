/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** Lets an injector fail softly where no target class on the host still declares the method it selects. */
final class MixinMissingTargetMethods {

    private static final Logger LOGGER = LoggerFactory.getLogger("Retromod");
    private static final String MIXIN_DESC = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final String MIXINEXTRAS_INJECTORS = "Lcom/llamalad7/mixinextras/injector/";

    private MixinMissingTargetMethods() {}

    /** Gives each MixinExtras injector whose selector names no method of any target {@code require = 0}; true when one changed. */
    static boolean apply(ClassNode mixin, Function<String, ClassNode> host) {
        List<ClassNode> targets = readTargets(mixin, host);
        if (targets == null) return false;
        boolean changed = false;
        for (MethodNode handler : mixin.methods) {
            if (handler.visibleAnnotations == null) continue;
            for (AnnotationNode injector : handler.visibleAnnotations) {
                // Retromod gives core injectors require = 0 already, but a MixinExtras one keeps the config's defaultRequire.
                if (!injector.desc.startsWith(MIXINEXTRAS_INJECTORS) || alreadySoft(injector)) continue;
                List<String> names = selectedNames(injector);
                if (names == null || declaresAny(targets, names)) continue;
                // With require 1 a selector that finds no method stops the game, as a container screen's scroll hook does on
                // 26.4, which leaves scrolling to the slot widgets. With 0 only that hook is lost.
                setRequireZero(injector);
                changed = true;
                LOGGER.debug("Let {}.{} fail softly: no target of the mixin still declares {}", mixin.name, handler.name, names);
            }
        }
        return changed;
    }

    /** Every target of the mixin as the host has it, or null when one is missing, unreadable, or named by a pattern. */
    private static List<ClassNode> readTargets(ClassNode mixin, Function<String, ClassNode> host) {
        List<ClassNode> targets = new ArrayList<>();
        for (List<AnnotationNode> annotations : java.util.Arrays.asList(mixin.visibleAnnotations, mixin.invisibleAnnotations)) {
            if (annotations == null) continue;
            for (AnnotationNode annotation : annotations) {
                if (!MIXIN_DESC.equals(annotation.desc)) continue;
                List<String> names = new ArrayList<>();
                for (Object type : list(value(annotation, "value"))) if (type instanceof Type t) names.add(t.getInternalName());
                for (Object name : list(value(annotation, "targets"))) if (name instanceof String s) names.add(s.replace('.', '/'));
                for (String name : names) {
                    ClassNode target = host.apply(name);
                    // A target the host cannot show may hold the method, so the mod's require stays.
                    if (target == null) return null;
                    targets.add(target);
                }
            }
        }
        return targets.isEmpty() ? null : targets;
    }

    /** The plain method names the injector selects, or null when any selector is a pattern, a constructor or not a name. */
    private static List<String> selectedNames(AnnotationNode injector) {
        List<String> names = new ArrayList<>();
        for (Object selector : list(value(injector, "method"))) {
            if (!(selector instanceof String text)) return null;
            String name = text;
            int owner = name.indexOf(';');
            if (name.startsWith("L") && owner > 0) name = name.substring(owner + 1);
            int desc = name.indexOf('(');
            if (desc >= 0) name = name.substring(0, desc);
            if (name.isEmpty() || name.startsWith("<") || name.contains("*") || name.contains("/") || name.contains(" ")
                    || name.contains(":")) {
                return null;
            }
            names.add(name);
        }
        return names.isEmpty() ? null : names;
    }

    private static boolean declaresAny(List<ClassNode> targets, List<String> names) {
        for (ClassNode target : targets) {
            for (MethodNode method : target.methods) if (names.contains(method.name)) return true;
        }
        return false;
    }

    private static boolean alreadySoft(AnnotationNode injector) {
        return Integer.valueOf(0).equals(value(injector, "require"));
    }

    private static void setRequireZero(AnnotationNode injector) {
        if (injector.values == null) injector.values = new ArrayList<>();
        for (int i = 0; i + 1 < injector.values.size(); i += 2) {
            if ("require".equals(injector.values.get(i))) {
                injector.values.set(i + 1, 0);
                return;
            }
        }
        injector.values.add("require");
        injector.values.add(0);
    }

    private static Object value(AnnotationNode annotation, String key) {
        if (annotation.values == null) return null;
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i))) return annotation.values.get(i + 1);
        }
        return null;
    }

    private static List<?> list(Object value) {
        return value instanceof List<?> list ? list : List.of();
    }
}
