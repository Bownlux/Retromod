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
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.SourceInterpreter;
import org.objectweb.asm.tree.analysis.SourceValue;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Follows an injection at a GUI draw call that 26.4 retyped from {@code RenderPipeline} to {@code GuiPipeline}. */
public final class MixinGuiPipelineCalls {

    static final String EXTRACTOR = "net/minecraft/client/gui/GuiGraphicsExtractor";
    static final String GUI_PIPELINE = "net/minecraft/client/gui/GuiPipeline";
    static final String PIPELINE = "com/mojang/blaze3d/pipeline/RenderPipeline";
    private static final Set<String> DRAWS = Set.of("blit", "blitSprite", "innerBlit");
    // 26.3 named the class in renderpearl; the 26.4 class move turns it back into blaze3d before this runs.
    private static final List<String> OLD_PIPELINES = List.of("L" + PIPELINE + ";", "Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;");
    private static final String AT = "Lorg/spongepowered/asm/mixin/injection/At;";
    private static final String ARGS = "org/spongepowered/asm/mixin/injection/invoke/arg/Args";
    private static final String GENERIC_REF = "Lcom/llamalad7/mixinextras/sugar/ref/LocalRef;";
    private static final String OPERATION = "com/llamalad7/mixinextras/injector/wrapoperation/Operation";
    private static final Map<String, String> INJECTORS = Map.of(
            "Lorg/spongepowered/asm/mixin/injection/Inject;", "Inject",
            "Lorg/spongepowered/asm/mixin/injection/ModifyArg;", "ModifyArg",
            "Lorg/spongepowered/asm/mixin/injection/ModifyArgs;", "ModifyArgs",
            "Lorg/spongepowered/asm/mixin/injection/Redirect;", "Redirect",
            "Lcom/llamalad7/mixinextras/injector/WrapWithCondition;", "WrapWithCondition",
            "Lcom/llamalad7/mixinextras/injector/v2/WrapWithCondition;", "WrapWithCondition",
            "Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;", "WrapOperation");

    private MixinGuiPipelineCalls() {}

    /** Returns the class with every injection it could follow, or the same bytes when none applies. */
    public static byte[] apply(byte[] classBytes, FuzzyMethodResolver host) {
        return apply(classBytes, host, null);
    }

    /** As above; when {@code links} finds something the mixin's code would fail to load, the mixin stays as it was. */
    static byte[] apply(byte[] classBytes, FuzzyMethodResolver host, MixinLinkCheck links) {
        if (classBytes == null || host == null || !host.isIndexed()) return classBytes;
        // Only a mixin whose constant pool names one of the draws can have such a point.
        String text = new String(classBytes, StandardCharsets.ISO_8859_1);
        if (!text.contains(EXTRACTOR + ";blit") && !text.contains(EXTRACTOR + ";innerBlit")) return classBytes;
        if (!host.hasMethod(GUI_PIPELINE, "pipeline", "()L" + PIPELINE + ";")) return classBytes;
        ClassNode classNode = new ClassNode();
        new ClassReader(classBytes).accept(classNode, 0);
        if ((classNode.access & Opcodes.ACC_INTERFACE) != 0) return classBytes;
        boolean retyped = false;
        boolean changed = false;
        for (MethodNode handler : classNode.methods) {
            Result result = follow(handler, host);
            changed |= result != Result.NONE;
            retyped |= result == Result.RETYPED;
        }
        if (!changed) return classBytes;
        // A followed point wakes the handler, so the mixin's code must link on the host or it stays inert as before. The
        // mixin already applies, so a class from another jar loaded on 26.3 too and does not hold the point back.
        if (links != null && links.firstMissingOnHost(classNode) != null) return classBytes;
        // A retyped handler stores a new local, so its frames are computed again; a moved point alone keeps them.
        ClassWriter writer = retyped ? new com.retromod.util.SafeClassWriter(ClassWriter.COMPUTE_FRAMES) : new ClassWriter(0);
        classNode.accept(writer);
        return writer.toByteArray();
    }

    enum Result { NONE, MOVED, RETYPED }

    /** Moves each of the handler's points on an old draw to the new draw, retyping the handler where the call's arguments reach it. */
    static Result follow(MethodNode handler, FuzzyMethodResolver host) {
        AnnotationNode injector = null;
        String kind = null;
        for (AnnotationNode annotation : annotations(handler)) {
            if (INJECTORS.containsKey(annotation.desc)) {
                injector = annotation;
                kind = INJECTORS.get(annotation.desc);
            }
        }
        if (injector == null) return Result.NONE;
        List<AnnotationNode> moved = new ArrayList<>();
        String oldPipeline = null;
        for (AnnotationNode at : points(injector)) {
            String target = stringValue(at, "target");
            String old = target == null ? null : oldPipelineOf(target, host);
            if (old == null) continue;
            if (oldPipeline != null && !oldPipeline.equals(old)) return Result.NONE;
            oldPipeline = old;
            moved.add(at);
        }
        if (moved.isEmpty()) return Result.NONE;
        Result result = switch (kind) {
            case "Inject" -> Result.MOVED;
            // The pipeline is the call's first argument; a handler that changes it would hand over the old type.
            case "ModifyArg" -> modifiesPipeline(handler, injector, oldPipeline) ? Result.NONE : Result.MOVED;
            case "ModifyArgs" -> touchesFirstArgument(handler) ? Result.NONE : Result.MOVED;
            default -> retypePipelineParameter(handler, kind.equals("WrapOperation"), oldPipeline) ? Result.RETYPED : Result.NONE;
        };
        if (result == Result.NONE) return result;
        for (AnnotationNode at : moved) {
            put(at, "target", stringValue(at, "target").replace(oldPipeline, "L" + GUI_PIPELINE + ";"));
        }
        return result;
    }

    /** The old pipeline descriptor a draw call target starts with, when the host has the draw only with a GuiPipeline. */
    private static String oldPipelineOf(String target, FuzzyMethodResolver host) {
        if (!target.startsWith("L" + EXTRACTOR + ";")) return null;
        String rest = target.substring(EXTRACTOR.length() + 2);
        int paren = rest.indexOf('(');
        if (paren < 0 || !DRAWS.contains(rest.substring(0, paren))) return null;
        String name = rest.substring(0, paren);
        String desc = rest.substring(paren);
        for (String old : OLD_PIPELINES) {
            if (!desc.startsWith("(" + old)) continue;
            String moved = "(L" + GUI_PIPELINE + ";" + desc.substring(old.length() + 1);
            if (host.hasMethod(EXTRACTOR, name, moved) && !host.hasMethod(EXTRACTOR, name, desc)) return old;
        }
        return null;
    }

    /** Whether the handler changes the pipeline, or takes the call's whole argument list, which includes it. */
    private static boolean modifiesPipeline(MethodNode handler, AnnotationNode injector, String oldPipeline) {
        if (value(injector, "index") instanceof Integer i && i == 0) return true;
        return Arrays.stream(Type.getArgumentTypes(handler.desc)).anyMatch(t -> t.getDescriptor().equals(oldPipeline));
    }

    /** Whether an Args handler may read or replace argument 0, the pipeline: any constant 0 in a handler that uses Args. */
    private static boolean touchesFirstArgument(MethodNode handler) {
        boolean usesArgs = false;
        boolean zero = false;
        for (AbstractInsnNode insn : handler.instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(ARGS)) usesArgs = true;
            if (insn.getOpcode() == Opcodes.ICONST_0) zero = true;
        }
        return usesArgs && zero;
    }

    /** Retypes the handler's pipeline parameter, right after the call's receiver, to GuiPipeline; true when it did. */
    private static boolean retypePipelineParameter(MethodNode handler, boolean wrapOperation, String oldPipeline) {
        Type[] args = Type.getArgumentTypes(handler.desc);
        if (args.length < 2 || !args[1].getDescriptor().equals(oldPipeline)) return false;
        boolean isStatic = (handler.access & Opcodes.ACC_STATIC) != 0;
        int slot = (isStatic ? 0 : 1) + args[0].getSize();
        String newParam = "L" + GUI_PIPELINE + ";";
        String signature = handler.signature;
        if (signature != null) {
            int params = signature.indexOf(')');
            String head = signature.substring(0, params);
            // The pipeline appears once among the parameters, or the Signature cannot be rewritten in step.
            if (head.indexOf(oldPipeline) < 0 || head.indexOf(oldPipeline) != head.lastIndexOf(oldPipeline)) {
                if (Arrays.stream(args).anyMatch(t -> t.getDescriptor().equals(GENERIC_REF))) return false;
                signature = null;
            } else {
                signature = head.replace(oldPipeline, newParam) + signature.substring(params);
            }
        }
        // A handler that assigns the parameter would store a RenderPipeline in a GuiPipeline slot.
        for (AbstractInsnNode insn : handler.instructions) {
            if (insn instanceof VarInsnNode var && var.var == slot && var.getOpcode() == Opcodes.ASTORE) return false;
        }
        // The original call casts its pipeline argument to GuiPipeline, so it may only ever receive this parameter.
        if (wrapOperation && !passesOnItsOwnPipeline(handler, slot)) return false;
        // Code that reads the parameter gets the RenderPipeline the GuiPipeline draws with, from a fresh local.
        int fresh = handler.maxLocals;
        boolean read = false;
        for (AbstractInsnNode insn : handler.instructions.toArray()) {
            if (!(insn instanceof VarInsnNode var) || var.var != slot) continue;
            // An element of the Operation's argument array stays the GuiPipeline the call now takes.
            if (wrapOperation && nextReal(insn) != null && nextReal(insn).getOpcode() == Opcodes.AASTORE) continue;
            var.var = fresh;
            read = true;
        }
        if (read) {
            InsnList prologue = new InsnList();
            prologue.add(new VarInsnNode(Opcodes.ALOAD, slot));
            prologue.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, GUI_PIPELINE, "pipeline", "()L" + PIPELINE + ";", false));
            prologue.add(new VarInsnNode(Opcodes.ASTORE, fresh));
            handler.instructions.insert(prologue);
            handler.maxLocals = fresh + 1;
        }
        args[1] = Type.getType(newParam);
        handler.desc = Type.getMethodDescriptor(Type.getReturnType(handler.desc), args);
        handler.signature = signature;
        if (handler.localVariables != null) {
            for (LocalVariableNode local : handler.localVariables) {
                if (local.index == slot) {
                    local.desc = newParam;
                    local.signature = null;
                }
            }
        }
        return true;
    }

    /** Whether a WrapOperation handler hands the original call nothing but its own pipeline parameter. */
    private static boolean passesOnItsOwnPipeline(MethodNode handler, int pipelineSlot) {
        // The Operation must stay in the handler, since a lambda or helper that calls it would get the converted
        // RenderPipeline, and each value stored at index 1 of an argument array, the call's pipeline, must be the parameter.
        Set<Integer> operations = new HashSet<>();
        int slot = (handler.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
        for (Type argument : Type.getArgumentTypes(handler.desc)) {
            if (argument.getSort() == Type.OBJECT && argument.getInternalName().equals(OPERATION)) operations.add(slot);
            slot += argument.getSize();
        }
        PipelineUses uses = new PipelineUses(operations, pipelineSlot);
        try {
            new Analyzer<>(uses).analyze("java/lang/Object", handler);
        } catch (AnalyzerException e) {
            return false;
        }
        return uses.safe;
    }

    /** Watches every value the handler's code consumes for an Operation leaving it or a foreign pipeline reaching it. */
    private static final class PipelineUses extends SourceInterpreter {
        private final Set<Integer> operations;
        private final int pipelineSlot;
        boolean safe = true;

        PipelineUses(Set<Integer> operations, int pipelineSlot) {
            super(Opcodes.ASM9);
            this.operations = operations;
            this.pipelineSlot = pipelineSlot;
        }

        @Override
        public SourceValue copyOperation(AbstractInsnNode insn, SourceValue value) {
            // A load reads the local itself; a store or a stack copy would let the Operation travel on.
            if (!(insn instanceof VarInsnNode var && var.getOpcode() >= Opcodes.ILOAD && var.getOpcode() <= Opcodes.ALOAD)
                    && fromOperation(value)) {
                safe = false;
            }
            return super.copyOperation(insn, value);
        }

        @Override
        public SourceValue unaryOperation(AbstractInsnNode insn, SourceValue value) {
            if (fromOperation(value)) safe = false;
            return super.unaryOperation(insn, value);
        }

        @Override
        public SourceValue binaryOperation(AbstractInsnNode insn, SourceValue value1, SourceValue value2) {
            if (fromOperation(value1) || fromOperation(value2)) safe = false;
            return super.binaryOperation(insn, value1, value2);
        }

        @Override
        public SourceValue ternaryOperation(AbstractInsnNode insn, SourceValue array, SourceValue index, SourceValue value) {
            if (fromOperation(array) || fromOperation(index) || fromOperation(value)) safe = false;
            if (insn.getOpcode() == Opcodes.AASTORE && isConstantOne(index) && !onlyLoads(value, pipelineSlot)) safe = false;
            return super.ternaryOperation(insn, array, index, value);
        }

        @Override
        public SourceValue naryOperation(AbstractInsnNode insn, List<? extends SourceValue> values) {
            // Only the Operation's own call may take it, as its receiver.
            boolean call = insn instanceof MethodInsnNode method && method.owner.equals(OPERATION) && method.name.equals("call");
            for (int i = 0; i < values.size(); i++) {
                if (fromOperation(values.get(i)) && !(call && i == 0)) safe = false;
            }
            return super.naryOperation(insn, values);
        }

        @Override
        public void returnOperation(AbstractInsnNode insn, SourceValue value, SourceValue expected) {
            if (fromOperation(value)) safe = false;
            super.returnOperation(insn, value, expected);
        }

        private boolean fromOperation(SourceValue value) {
            for (AbstractInsnNode source : value.insns) {
                if (source instanceof VarInsnNode var && var.getOpcode() == Opcodes.ALOAD && operations.contains(var.var)) return true;
            }
            return false;
        }

        private static boolean isConstantOne(SourceValue index) {
            return index.insns.size() == 1 && index.insns.iterator().next().getOpcode() == Opcodes.ICONST_1;
        }

        private static boolean onlyLoads(SourceValue value, int slot) {
            if (value.insns.isEmpty()) return false;
            for (AbstractInsnNode source : value.insns) {
                if (!(source instanceof VarInsnNode var && var.getOpcode() == Opcodes.ALOAD && var.var == slot)) return false;
            }
            return true;
        }
    }

    private static AbstractInsnNode nextReal(AbstractInsnNode insn) {
        AbstractInsnNode next = insn.getNext();
        while (next != null && next.getOpcode() < 0) next = next.getNext();
        return next;
    }

    /** The injector's own points and its slices' bounds. */
    private static List<AnnotationNode> points(AnnotationNode injector) {
        List<AnnotationNode> points = new ArrayList<>();
        collect(value(injector, "at"), points);
        Object slices = value(injector, "slice");
        for (Object slice : slices instanceof List<?> list ? list : Arrays.asList(slices)) {
            if (slice instanceof AnnotationNode node) {
                collect(value(node, "from"), points);
                collect(value(node, "to"), points);
            }
        }
        return points;
    }

    private static void collect(Object value, List<AnnotationNode> out) {
        if (value instanceof AnnotationNode node && AT.equals(node.desc)) out.add(node);
        if (value instanceof List<?> list) for (Object item : list) collect(item, out);
    }

    private static List<AnnotationNode> annotations(MethodNode method) {
        List<AnnotationNode> all = new ArrayList<>();
        if (method.visibleAnnotations != null) all.addAll(method.visibleAnnotations);
        if (method.invisibleAnnotations != null) all.addAll(method.invisibleAnnotations);
        return all;
    }

    private static Object value(AnnotationNode annotation, String key) {
        if (annotation.values == null) return null;
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i))) return annotation.values.get(i + 1);
        }
        return null;
    }

    private static String stringValue(AnnotationNode annotation, String key) {
        return value(annotation, key) instanceof String s ? s : null;
    }

    private static void put(AnnotationNode annotation, String key, Object value) {
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i))) {
                annotation.values.set(i + 1, value);
                return;
            }
        }
    }
}
