/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.signature.SignatureReader;
import org.objectweb.asm.signature.SignatureVisitor;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Proves that each local an {@code @Inject} handler captures by name is the same local in a host method it would wake in. */
final class MixinInjectLocalCaptures {

    private static final String LOCAL = "Lcom/llamalad7/mixinextras/sugar/Local;";
    // Sugar that does not read the injected method's locals.
    private static final Set<String> SHARED = Set.of("Lcom/llamalad7/mixinextras/sugar/Share;",
            "Lcom/llamalad7/mixinextras/sugar/Cancellable;");
    private static final String REF_PACKAGE = "com/llamalad7/mixinextras/sugar/ref/";
    // A primitive reference holds its local's primitive type.
    private static final Map<String, String> PRIMITIVE_REFS = Map.of(
            "LocalBooleanRef", "Z", "LocalByteRef", "B", "LocalCharRef", "C", "LocalShortRef", "S",
            "LocalIntRef", "I", "LocalLongRef", "J", "LocalFloatRef", "F", "LocalDoubleRef", "D");

    private MixinInjectLocalCaptures() {}

    /** One {@code @Local(name = ...)}: the name it reads and the type that local must have. */
    private record NamedCapture(String name, String descriptor) {}

    /** Whether each local the handler captures by name is one local of that name and type at the call in every host method. */
    static boolean provenAt(MethodNode handler, AnnotationNode inject, List<MethodNode> hostMethods, MethodInsnNode call) {
        // The old LocalCapture reads the whole frame, which this does not follow.
        if (value(inject, "locals") != null) return false;
        // A handler that takes a target argument, or that no host method makes the call for, stays unproven.
        List<NamedCapture> captures = namedCaptures(handler);
        if (captures == null || hostMethods.isEmpty()) return false;
        for (MethodNode method : hostMethods) {
            AbstractInsnNode site = callIn(method, call);
            if (site == null || !capturesResolve(method, site, captures)) return false;
        }
        return true;
    }

    /** The handler's captures by name after its CallbackInfo, or null for any other parameter it takes. */
    private static List<NamedCapture> namedCaptures(MethodNode handler) {
        Type[] args = Type.getArgumentTypes(handler.desc);
        // A target argument before the callback would need the re-signed method's arguments.
        if (args.length == 0 || MixinHandlerResignature.callbackIndex(args) != 0) return null;
        String[] refArguments = typeArguments(handler.signature, args.length);
        List<NamedCapture> captures = new ArrayList<>();
        for (int i = 1; i < args.length; i++) {
            AnnotationNode sugar = soleSugar(handler, i, args.length);
            if (sugar == null) return null;
            if (SHARED.contains(sugar.desc)) continue;
            // Only a name says which local the author meant; a type or ordinal picks among what the host has now.
            if (!(value(sugar, "name") instanceof List<?> names) || names.size() != 1 || value(sugar, "index") != null
                    || value(sugar, "ordinal") != null || Boolean.TRUE.equals(value(sugar, "argsOnly"))) {
                return null;
            }
            String descriptor = capturedDescriptor(args[i], refArguments[i]);
            if (descriptor == null) return null;
            captures.add(new NamedCapture(String.valueOf(names.get(0)), descriptor));
        }
        return captures;
    }

    /** The one Mixin annotation on parameter {@code index}, when it is sugar, or null. */
    private static AnnotationNode soleSugar(MethodNode handler, int index, int count) {
        AnnotationNode found = null;
        for (List<AnnotationNode>[] table : Arrays.asList(handler.visibleParameterAnnotations,
                handler.invisibleParameterAnnotations)) {
            if (table == null) continue;
            if (table.length != count) return null;
            if (table[index] == null) continue;
            for (AnnotationNode annotation : table[index]) {
                if (!annotation.desc.startsWith("Lorg/spongepowered/") && !annotation.desc.startsWith("Lcom/llamalad7/")) continue;
                if (found != null || (!LOCAL.equals(annotation.desc) && !SHARED.contains(annotation.desc))) return null;
                found = annotation;
            }
        }
        return found;
    }

    /** The type the captured local has: the parameter's, or what its reference holds. */
    private static String capturedDescriptor(Type parameter, String refArgument) {
        if (parameter.getSort() != Type.OBJECT || !parameter.getInternalName().startsWith(REF_PACKAGE)) {
            return parameter.getDescriptor();
        }
        String simple = parameter.getInternalName().substring(REF_PACKAGE.length());
        if (PRIMITIVE_REFS.containsKey(simple)) return PRIMITIVE_REFS.get(simple);
        // A LocalRef names its local's type only in the generic signature.
        return "LocalRef".equals(simple) && refArgument != null ? "L" + refArgument + ";" : null;
    }

    /** Whether each capture is exactly one local of its name and type, live at the call and right after it. */
    private static boolean capturesResolve(MethodNode method, AbstractInsnNode site, List<NamedCapture> captures) {
        if (method.localVariables == null) return false;
        int at = method.instructions.indexOf(site);
        for (NamedCapture capture : captures) {
            int matches = 0;
            for (LocalVariableNode local : method.localVariables) {
                if (!local.name.equals(capture.name())) continue;
                int start = method.instructions.indexOf(local.start);
                int end = method.instructions.indexOf(local.end);
                // An injection after the call reads the local just past it, so it must live across the call.
                if (start > at || end <= at + 1) continue;
                if (!local.desc.equals(capture.descriptor())) return false;
                matches++;
            }
            if (matches != 1) return false;
        }
        return true;
    }

    /** The method's one call of {@code call}, or null when it makes none or several. */
    private static AbstractInsnNode callIn(MethodNode method, MethodInsnNode call) {
        AbstractInsnNode found = null;
        if (method.instructions == null) return null;
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode candidate && candidate.owner.equals(call.owner)
                    && candidate.name.equals(call.name) && candidate.desc.equals(call.desc)) {
                if (found != null) return null;
                found = insn;
            }
        }
        return found;
    }

    /** Each parameter's first type argument from a method signature, as an internal name, or null where it has none. */
    private static String[] typeArguments(String signature, int count) {
        String[] found = new String[count];
        if (signature == null) return found;
        try {
            new SignatureReader(signature).accept(new SignatureVisitor(Opcodes.ASM9) {
                private int parameter = -1;

                @Override
                public SignatureVisitor visitParameterType() {
                    parameter++;
                    return new SignatureVisitor(Opcodes.ASM9) {
                        @Override
                        public SignatureVisitor visitTypeArgument(char wildcard) {
                            int owner = parameter;
                            return new SignatureVisitor(Opcodes.ASM9) {
                                @Override
                                public void visitClassType(String name) {
                                    if (owner < count && found[owner] == null) found[owner] = name;
                                }
                            };
                        }
                    };
                }
            });
        } catch (RuntimeException unreadable) {
            return new String[count];
        }
        return found;
    }

    private static Object value(AnnotationNode annotation, String key) {
        if (annotation.values == null) return null;
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i))) return annotation.values.get(i + 1);
        }
        return null;
    }
}
