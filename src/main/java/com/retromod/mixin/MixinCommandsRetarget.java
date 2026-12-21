/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.FuzzyMethodResolver;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Moves an old command registration hook on the {@code Commands} constructor onto 26.4's {@code registerVanillaCommands}. */
public final class MixinCommandsRetarget {

    private static final String COMMANDS = "net/minecraft/commands/Commands";
    private static final String DISPATCHER = "Lcom/mojang/brigadier/CommandDispatcher;";
    private static final String SELECTION = "Lnet/minecraft/commands/Commands$CommandSelection;";
    private static final String CONTEXT = "Lnet/minecraft/commands/CommandBuildContext;";
    private static final String OLD_CONSTRUCTOR = "(" + SELECTION + CONTEXT + ")V";
    private static final String REGISTER = "registerVanillaCommands";
    private static final String REGISTER_DESC = "(" + DISPATCHER + SELECTION + CONTEXT + ")V";
    private static final String CALLBACK = "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;";
    private static final String INJECT = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    private static final String SHADOW = "Lorg/spongepowered/asm/mixin/Shadow;";
    // 26.3 registered every vanilla command, then set the dispatcher's result consumer; hooks sat at either end.
    private static final String SET_CONSUMER = "Lcom/mojang/brigadier/CommandDispatcher;setConsumer(Lcom/mojang/brigadier/ResultConsumer;)V";

    private MixinCommandsRetarget() {}

    /** Returns the mixin with each constructor hook moved onto {@code registerVanillaCommands}, or the same bytes. */
    public static byte[] apply(byte[] classBytes, FuzzyMethodResolver host, MixinLinkCheck links) {
        if (classBytes == null || host == null || !host.isIndexed()) return classBytes;
        ClassNode outline = new ClassNode();
        new ClassReader(classBytes).accept(outline, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        if ((outline.access & Opcodes.ACC_INTERFACE) != 0 || !COMMANDS.equals(MixinHostDriftRepair.soleRemappedTarget(outline))) {
            return classBytes;
        }
        // 26.4's Commands keeps no dispatcher: its constructor takes a callback that fills a new one, and the static
        // registerVanillaCommands(dispatcher, selection, context) registers the vanilla commands into it. A 26.3 hook at the
        // constructor's end, or just before setConsumer, read the finished dispatcher from the shadow; on 26.4 it runs when
        // registerVanillaCommands returns and takes the same dispatcher as its first argument. Only such a host moves it.
        if (!host.hasMethod(COMMANDS, REGISTER, REGISTER_DESC) || host.hasMethod(COMMANDS, "<init>", OLD_CONSTRUCTOR)
                || host.hasFieldName(COMMANDS, "dispatcher")) {
            return classBytes;
        }
        ClassNode mixin = new ClassNode();
        new ClassReader(classBytes).accept(mixin, 0);
        FieldNode dispatcher = dispatcherShadow(mixin);
        List<MethodNode> hooks = new ArrayList<>();
        for (MethodNode method : mixin.methods) {
            if (isConstructorHook(method)) hooks.add(method);
        }
        if (hooks.isEmpty()) return classBytes;
        for (MethodNode hook : hooks) {
            if (!movable(mixin, hook, dispatcher)) return classBytes;
        }
        for (MethodNode hook : hooks) move(mixin, hook, dispatcher);
        // The shadow goes only when nothing else in the mixin reads it.
        if (dispatcher != null && !readsField(mixin, dispatcher)) mixin.fields.remove(dispatcher);
        // A moved hook now runs, so the mixin's code must link on the host or it stays as it was.
        if (links != null && links.firstMissing(mixin, null) != null) return classBytes;
        ClassWriter writer = new com.retromod.util.SafeClassWriter(ClassWriter.COMPUTE_FRAMES);
        mixin.accept(writer);
        return writer.toByteArray();
    }

    /** An {@code @Inject} on the old constructor at its end or right before it set the result consumer. */
    private static boolean isConstructorHook(MethodNode method) {
        AnnotationNode inject = annotation(method, INJECT);
        if (inject == null || !(value(inject, "method") instanceof List<?> selectors) || selectors.size() != 1) return false;
        String selector = String.valueOf(selectors.get(0));
        if (!selector.equals("<init>") && !selector.equals("<init>" + OLD_CONSTRUCTOR)) return false;
        AnnotationNode at = soleAt(inject);
        if (at == null) return false;
        String kind = String.valueOf(value(at, "value"));
        if (kind.equals("RETURN") || kind.equals("TAIL")) return true;
        Object shift = value(at, "shift");
        boolean before = shift == null || (shift instanceof String[] e && e[1].equals("BEFORE"));
        return kind.equals("INVOKE") && SET_CONSUMER.equals(value(at, "target")) && before && value(at, "ordinal") == null;
    }

    /** Whether the hook can become static: the constructor's arguments or none, no locals capture, this only for the dispatcher. */
    private static boolean movable(ClassNode mixin, MethodNode hook, FieldNode dispatcher) {
        if ((hook.access & Opcodes.ACC_STATIC) != 0 || value(annotation(hook, INJECT), "locals") != null) return false;
        if (!hook.desc.equals("(" + SELECTION + CONTEXT + CALLBACK + ")V") && !hook.desc.equals("(" + CALLBACK + ")V")) return false;
        for (AbstractInsnNode insn : hook.instructions) {
            if (insn instanceof VarInsnNode var && var.var == 0) {
                if (var.getOpcode() != Opcodes.ALOAD || dispatcher == null || !readsDispatcher(mixin, next(insn), dispatcher)) return false;
            }
            if (insn instanceof IincInsnNode inc && inc.var == 0) return false;
        }
        return true;
    }

    /** Makes the hook a static handler of registerVanillaCommands that reads the dispatcher from its first argument. */
    private static void move(ClassNode mixin, MethodNode hook, FieldNode dispatcher) {
        boolean full = hook.desc.startsWith("(" + SELECTION);
        // Instance slots: this 0 then the arguments. Static slots: dispatcher 0, selection 1, context 2, callback 3.
        int shift = full ? 0 : 2;
        for (AbstractInsnNode insn : hook.instructions.toArray()) {
            if (insn instanceof VarInsnNode var) {
                if (var.var == 0) {
                    // this.dispatcher becomes the dispatcher argument.
                    hook.instructions.remove(next(insn));
                    continue;
                }
                var.var = remap(var.var, full);
            } else if (insn instanceof IincInsnNode inc) {
                inc.var = remap(inc.var, full);
            }
        }
        if (hook.localVariables != null) {
            List<LocalVariableNode> kept = new ArrayList<>();
            for (LocalVariableNode local : hook.localVariables) {
                if (local.index == 0) continue;
                local.index = remap(local.index, full);
                kept.add(local);
            }
            hook.localVariables = kept;
        }
        hook.access = MixinStaticTargetHandlers.privateStatic(hook.access);
        hook.desc = "(" + DISPATCHER + SELECTION + CONTEXT + CALLBACK + ")V";
        hook.signature = null;
        hook.parameters = null;
        hook.visibleParameterAnnotations = null;
        hook.invisibleParameterAnnotations = null;
        hook.visibleAnnotableParameterCount = 0;
        hook.invisibleAnnotableParameterCount = 0;
        hook.maxLocals = hook.maxLocals + shift;
        AnnotationNode inject = annotation(hook, INJECT);
        put(inject, "method", new ArrayList<>(List.of(REGISTER + REGISTER_DESC)));
        AnnotationNode at = soleAt(inject);
        at.values = new ArrayList<>(List.of("value", "RETURN"));
    }

    /** The new slot of an old one: the full form keeps its slots, the callback-only form moves past the new arguments. */
    private static int remap(int slot, boolean full) {
        return full ? slot : slot + 2;
    }

    private static boolean readsDispatcher(ClassNode mixin, AbstractInsnNode insn, FieldNode dispatcher) {
        return insn instanceof FieldInsnNode get && get.getOpcode() == Opcodes.GETFIELD && get.owner.equals(mixin.name)
                && get.name.equals(dispatcher.name) && get.desc.equals(dispatcher.desc);
    }

    private static boolean readsField(ClassNode mixin, FieldNode field) {
        for (MethodNode method : mixin.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof FieldInsnNode access && access.owner.equals(mixin.name) && access.name.equals(field.name)) return true;
            }
        }
        return false;
    }

    private static FieldNode dispatcherShadow(ClassNode mixin) {
        for (FieldNode field : mixin.fields) {
            if (field.desc.equals(DISPATCHER) && hasShadow(field) && (field.name.equals("dispatcher") || field.name.equals("shadow$dispatcher"))) {
                return field;
            }
        }
        return null;
    }

    private static boolean hasShadow(FieldNode field) {
        for (List<AnnotationNode> list : Arrays.asList(field.visibleAnnotations, field.invisibleAnnotations)) {
            if (list == null) continue;
            for (AnnotationNode annotation : list) if (SHADOW.equals(annotation.desc)) return true;
        }
        return false;
    }

    private static AbstractInsnNode next(AbstractInsnNode insn) {
        AbstractInsnNode next = insn.getNext();
        while (next != null && next.getOpcode() < 0) next = next.getNext();
        return next;
    }

    /** The injector's one point, written as a list of one or as the annotation itself. */
    private static AnnotationNode soleAt(AnnotationNode inject) {
        Object at = value(inject, "at");
        if (at instanceof List<?> list) at = list.size() == 1 ? list.get(0) : null;
        return at instanceof AnnotationNode node ? node : null;
    }

    private static AnnotationNode annotation(MethodNode method, String desc) {
        for (List<AnnotationNode> list : Arrays.asList(method.visibleAnnotations, method.invisibleAnnotations)) {
            if (list == null) continue;
            for (AnnotationNode annotation : list) if (desc.equals(annotation.desc)) return annotation;
        }
        return null;
    }

    private static Object value(AnnotationNode annotation, String key) {
        if (annotation == null || annotation.values == null) return null;
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i))) return annotation.values.get(i + 1);
        }
        return null;
    }

    private static void put(AnnotationNode annotation, String key, Object value) {
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i))) {
                annotation.values.set(i + 1, value);
                return;
            }
        }
        annotation.values.add(key);
        annotation.values.add(value);
    }
}
