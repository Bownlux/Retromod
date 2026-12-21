/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.FuzzyMethodResolver;
import com.retromod.util.RetromodLog;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.signature.SignatureReader;
import org.objectweb.asm.signature.SignatureVisitor;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.LocalVariableAnnotationNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Makes an instance injector handler static when its target became static, or removes it when it reads the instance. */
public final class MixinStaticTargetHandlers {

    private static final Logger LOGGER = LoggerFactory.getLogger("retromod-mixin");
    private static final String INJECTION = "Lorg/spongepowered/asm/mixin/injection/";
    private static final String EXTRAS = "Lcom/llamalad7/mixinextras/injector/";
    // Every injector but @Inject, whose handlers the host-drift repair retypes, staticness included.
    static final Set<String> INJECTORS = Set.of(INJECTION + "Redirect;", INJECTION + "ModifyArg;", INJECTION + "ModifyArgs;",
            INJECTION + "ModifyVariable;", INJECTION + "ModifyConstant;", EXTRAS + "ModifyExpressionValue;",
            EXTRAS + "ModifyReturnValue;", EXTRAS + "ModifyReceiver;", EXTRAS + "WrapWithCondition;", EXTRAS + "v2/WrapWithCondition;",
            EXTRAS + "wrapoperation/WrapOperation;", EXTRAS + "wrapmethod/WrapMethod;");
    private static final byte[] MARKER = "Lorg/spongepowered/asm/mixin/Mixin;".getBytes(StandardCharsets.ISO_8859_1);
    private static final String SUGAR_LOCAL = "Lcom/llamalad7/mixinextras/sugar/Local;";

    private MixinStaticTargetHandlers() {}

    /** As below, without checking what the mixin's code would load. */
    public static byte[] apply(byte[] classBytes, FuzzyMethodResolver host) {
        return apply(classBytes, host, null);
    }

    /** Repairs each handler of a single-target mixin whose one target method is static on the host; the input when none. */
    static byte[] apply(byte[] classBytes, FuzzyMethodResolver host, MixinLinkCheck links) {
        if (classBytes == null || host == null || !host.isIndexed() || !contains(classBytes, MARKER)) return classBytes;
        ClassNode node = new ClassNode();
        try {
            new ClassReader(classBytes).accept(node, 0);
        } catch (RuntimeException e) {
            return classBytes;
        }
        String target = MixinHostDriftRepair.soleRemappedTarget(node);
        if (target == null || !host.hasClass(target)) return classBytes;
        Map<MethodNode, String> made = new LinkedHashMap<>();
        Map<MethodNode, String> removed = new LinkedHashMap<>();
        for (MethodNode handler : node.methods) {
            AnnotationNode injector = injector(handler);
            if (injector == null || (handler.access & Opcodes.ACC_STATIC) != 0) continue;
            FuzzyMethodResolver.MethodInfo live = soleTarget(host, target, MixinHostDriftRepair.soleSelector(injector));
            if (live == null || (live.access() & Opcodes.ACC_STATIC) == 0) continue;
            // Code of the mixin that calls the handler as an instance method keeps it as it is.
            if (namedInClass(node, handler)) continue;
            // An index counts the target's slots, which all moved down one when it lost this, so it would bind another local.
            if (namesTargetLocalByIndex(handler, injector)) {
                return declined(classBytes, node, handler.name + " names a local of the target by index");
            }
            String repaired = target.replace('/', '.') + "." + live.name();
            // Mixin refuses an instance handler on a static method, and the refusal takes the whole mixin with it.
            if (usesSlot(handler, 0)) removed.put(handler, repaired); else made.put(handler, repaired);
        }
        if (made.isEmpty() && removed.isEmpty()) return classBytes;
        // Mixin skipped the whole mixin before, so every other injector now applies and all its code runs; both must hold here.
        String stale = staleSibling(node, host, target, made.keySet(), removed.keySet());
        if (stale != null) return declined(classBytes, node, stale);
        node.methods.removeAll(removed.keySet());
        String missing = links == null ? null : links.firstMissing(node, null);
        if (missing != null) return declined(classBytes, node, "its code needs " + missing + ", which this host lacks");
        for (Map.Entry<MethodNode, String> entry : removed.entrySet()) {
            LOGGER.info("Removed the Mixin handler {}.{} because its target {} is now static and the handler reads the "
                    + "instance, which Mixin refuses. The mod no longer runs that handler.",
                    node.name.replace('/', '.'), entry.getKey().name, entry.getValue());
        }
        for (Map.Entry<MethodNode, String> entry : made.entrySet()) {
            makeStatic(entry.getKey());
            LOGGER.debug("Made the Mixin handler {}.{} static, as its target {} now is",
                    node.name.replace('/', '.'), entry.getKey().name, entry.getValue());
        }
        // The frames were shifted with the locals, so the class keeps them as they are.
        ClassWriter writer = new ClassWriter(0);
        node.accept(writer);
        return writer.toByteArray();
    }

    private static byte[] declined(byte[] classBytes, ClassNode node, String reason) {
        LOGGER.debug(RetromodLog.DETAIL, "Left the Mixin {} as it was, which Mixin skips on this host: {}", node.name, reason);
        return classBytes;
    }

    /** Whether a {@code @ModifyVariable} or a sugar {@code @Local} of the handler picks a local of the target by its slot. */
    private static boolean namesTargetLocalByIndex(MethodNode handler, AnnotationNode injector) {
        if (injector.desc.equals(INJECTION + "ModifyVariable;") && value(injector, "index") != null) return true;
        return hasIndex(handler.visibleParameterAnnotations) || hasIndex(handler.invisibleParameterAnnotations);
    }

    private static boolean hasIndex(List<AnnotationNode>[] parameters) {
        if (parameters == null) return false;
        for (List<AnnotationNode> annotations : parameters) {
            if (annotations == null) continue;
            for (AnnotationNode annotation : annotations) {
                if (value(annotation, "index") != null) return true;
            }
        }
        return false;
    }

    /** The first other injector that requires a match in a method of the target the host lacks, or that cannot bind; or null. */
    static String staleSibling(ClassNode node, FuzzyMethodResolver host, String target,
            Set<MethodNode> made, Set<MethodNode> removed) {
        for (MethodNode method : node.methods) {
            if (made.contains(method) || removed.contains(method)) continue;
            AnnotationNode injector = injector(method);
            if (injector == null) injector = annotation(method, INJECTION + "Inject;");
            if (injector == null || !(value(injector, "method") instanceof List<?> selectors)) continue;
            // A sugar argument the target no longer takes fails the whole mixin once its point matches, so none is allowed.
            String unbound = unboundArgument(method, host, target, selectors);
            if (unbound != null) return unbound;
            // Only an explicit require of 0 is known to allow no match; the config's default can be any count.
            if (Integer.valueOf(0).equals(value(injector, "require"))) continue;
            for (Object selector : selectors) {
                if (selector instanceof String text && provablyAbsent(host, target, text)) {
                    return method.name + " requires a match in " + text + ", which this host's " + target + " lacks";
                }
            }
        }
        return null;
    }

    /** Why a {@code @Local(argsOnly = true)} parameter of {@code method} finds no argument of its type in its one target, or null. */
    private static String unboundArgument(MethodNode method, FuzzyMethodResolver host, String target, List<?> selectors) {
        if (selectors.size() != 1 || !(selectors.get(0) instanceof String selector)) return null;
        FuzzyMethodResolver.MethodInfo live = soleTarget(host, target, selector);
        if (live == null) return null;
        List<Type> arguments = Arrays.asList(Type.getArgumentTypes(live.descriptor()));
        Type[] parameters = Type.getArgumentTypes(method.desc);
        for (int i = 0; i < parameters.length; i++) {
            AnnotationNode local = parameterAnnotation(method, i, SUGAR_LOCAL);
            // A local picked by index or among the body's locals is not checked here.
            if (local == null || !Boolean.TRUE.equals(value(local, "argsOnly")) || value(local, "index") != null) continue;
            // A LocalIntRef and the like name their argument's type; a LocalRef<T> names it only in its Signature.
            Type argument = MixinHostDriftRepair.localType(parameters[i]);
            if (argument == null) argument = refTypeArgument(method, i);
            if (argument == null) continue;
            Object ordinal = value(local, "ordinal");
            int needed = (ordinal instanceof Integer n ? n : 0) + 1;
            if (Collections.frequency(arguments, argument) < needed) {
                return method.name + " reads a " + argument.getClassName() + " argument that " + live.name()
                        + " no longer takes on this host";
            }
        }
        return null;
    }

    /** The class or array {@code T} of the {@code LocalRef<T>} parameter {@code index}, from the method's Signature, or null. */
    private static Type refTypeArgument(MethodNode method, int index) {
        if (method.signature == null) return null;
        TypeArgument argument = new TypeArgument();
        new SignatureReader(method.signature).accept(new SignatureVisitor(Opcodes.ASM9) {
            private int parameter = -1;

            @Override
            public SignatureVisitor visitParameterType() {
                if (++parameter != index) return this;
                return new SignatureVisitor(Opcodes.ASM9) {
                    @Override
                    public SignatureVisitor visitTypeArgument(char wildcard) {
                        return wildcard == INSTANCEOF ? argument : new SignatureVisitor(Opcodes.ASM9) {};
                    }
                };
            }
        });
        return argument.type();
    }

    /** The erasure of one type argument; a type variable has none here. */
    private static final class TypeArgument extends SignatureVisitor {
        private final StringBuilder arrays = new StringBuilder();
        private String className;
        private char base;

        TypeArgument() {
            super(Opcodes.ASM9);
        }

        @Override
        public SignatureVisitor visitArrayType() {
            arrays.append('[');
            return this;
        }

        @Override
        public void visitBaseType(char descriptor) {
            base = descriptor;
        }

        @Override
        public void visitClassType(String name) {
            className = name;
        }

        @Override
        public void visitInnerClassType(String name) {
            className = className + "$" + name;
        }

        // The type's own arguments are erased.
        @Override
        public SignatureVisitor visitTypeArgument(char wildcard) {
            return new SignatureVisitor(Opcodes.ASM9) {};
        }

        Type type() {
            if (base != 0) return Type.getType(arrays + String.valueOf(base));
            return className == null ? null : Type.getType(arrays + "L" + className + ";");
        }
    }

    private static AnnotationNode parameterAnnotation(MethodNode method, int index, String desc) {
        for (List<AnnotationNode>[] parameters : Arrays.asList(method.visibleParameterAnnotations,
                method.invisibleParameterAnnotations)) {
            if (parameters == null || index >= parameters.length || parameters[index] == null) continue;
            for (AnnotationNode annotation : parameters[index]) {
                if (desc.equals(annotation.desc)) return annotation;
            }
        }
        return null;
    }

    /** Whether a plain selector names a method the target lacks; a wildcard, pattern or other owner is never proven absent. */
    private static boolean provablyAbsent(FuzzyMethodResolver host, String target, String selector) {
        String qualifier = "L" + target + ";";
        String member = selector.startsWith(qualifier) ? selector.substring(qualifier.length()) : selector;
        int paren = member.indexOf('(');
        String name = paren < 0 ? member : member.substring(0, paren);
        String desc = paren < 0 ? null : member.substring(paren);
        if (name.isEmpty() || name.equals("<clinit>") || !name.matches("<init>|[A-Za-z_$][A-Za-z0-9_$]*")) return false;
        List<FuzzyMethodResolver.MethodInfo> candidates = name.equals("<init>")
                ? host.getConstructors(target) : host.getDeclaredMethods(target);
        for (FuzzyMethodResolver.MethodInfo method : candidates) {
            if (method.name().equals(name) && (desc == null || method.descriptor().equals(desc))) return false;
        }
        return true;
    }

    private static AnnotationNode injector(MethodNode method) {
        for (List<AnnotationNode> list : Arrays.asList(method.visibleAnnotations, method.invisibleAnnotations)) {
            if (list == null) continue;
            for (AnnotationNode annotation : list) {
                if (INJECTORS.contains(annotation.desc)) return annotation;
            }
        }
        return null;
    }

    private static AnnotationNode annotation(MethodNode method, String desc) {
        for (List<AnnotationNode> list : Arrays.asList(method.visibleAnnotations, method.invisibleAnnotations)) {
            if (list == null) continue;
            for (AnnotationNode annotation : list) {
                if (desc.equals(annotation.desc)) return annotation;
            }
        }
        return null;
    }

    private static Object value(AnnotationNode annotation, String key) {
        if (annotation.values == null) return null;
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i))) return annotation.values.get(i + 1);
        }
        return null;
    }

    /** The one method of the target a plain selector names, with or without its descriptor or owner; null for none or several. */
    static FuzzyMethodResolver.MethodInfo soleTarget(FuzzyMethodResolver host, String target, String selector) {
        if (selector == null) return null;
        String qualifier = "L" + target + ";";
        String member = selector.startsWith(qualifier) ? selector.substring(qualifier.length()) : selector;
        int paren = member.indexOf('(');
        String name = paren < 0 ? member : member.substring(0, paren);
        String desc = paren < 0 ? null : member.substring(paren);
        if (name.isEmpty() || name.contains(";") || name.contains("*") || name.contains("/") || name.startsWith("<")) return null;
        FuzzyMethodResolver.MethodInfo found = null;
        for (FuzzyMethodResolver.MethodInfo method : host.getDeclaredMethods(target)) {
            if (!method.name().equals(name) || (desc != null && !method.descriptor().equals(desc))) continue;
            if (found != null) return null;
            found = method;
        }
        return found;
    }

    private static boolean usesSlot(MethodNode method, int slot) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof VarInsnNode var && var.var == slot) return true;
            if (insn instanceof IincInsnNode inc && inc.var == slot) return true;
        }
        return false;
    }

    /** Whether the mixin calls the handler or names it in a method handle. */
    private static boolean namedInClass(ClassNode node, MethodNode handler) {
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call && call.owner.equals(node.name) && call.name.equals(handler.name)
                        && call.desc.equals(handler.desc)) return true;
                List<Object> constants = new ArrayList<>();
                if (insn instanceof InvokeDynamicInsnNode indy) {
                    constants.add(indy.bsm);
                    constants.addAll(Arrays.asList(indy.bsmArgs));
                }
                if (insn instanceof LdcInsnNode ldc) constants.add(ldc.cst);
                for (Object constant : constants) {
                    if (constant instanceof Handle h && h.getOwner().equals(node.name) && h.getName().equals(handler.name)
                            && h.getDesc().equals(handler.desc)) return true;
                }
            }
        }
        return false;
    }

    /** The access of a mixin method made static: private too, since Mixin refuses a static mixin method that is not. */
    static int privateStatic(int access) {
        return (access & ~(Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED)) | Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC;
    }

    /** Drops the instance slot: every local moves down one, and full frames lose their first local. */
    static void makeStatic(MethodNode handler) {
        handler.access = privateStatic(handler.access);
        for (AbstractInsnNode insn : handler.instructions) {
            if (insn instanceof VarInsnNode var) var.var--;
            if (insn instanceof IincInsnNode inc) inc.var--;
            // Compressed frames build on the method's first frame, which loses the instance by itself.
            if (insn instanceof FrameNode frame && (frame.type == Opcodes.F_FULL || frame.type == Opcodes.F_NEW)
                    && frame.local != null && !frame.local.isEmpty()) {
                frame.local = new ArrayList<>(frame.local.subList(1, frame.local.size()));
            }
        }
        if (handler.localVariables != null) {
            handler.localVariables.removeIf(local -> local.index == 0);
            for (LocalVariableNode local : handler.localVariables) local.index--;
        }
        for (List<LocalVariableAnnotationNode> list : Arrays.asList(handler.visibleLocalVariableAnnotations,
                handler.invisibleLocalVariableAnnotations)) {
            if (list == null) continue;
            for (LocalVariableAnnotationNode annotation : list) annotation.index.replaceAll(index -> index - 1);
        }
        handler.maxLocals = Math.max(0, handler.maxLocals - 1);
    }

    private static boolean contains(byte[] haystack, byte[] needle) {
        outer:
        for (int i = 0; i <= haystack.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) continue outer;
            }
            return true;
        }
        return false;
    }
}
