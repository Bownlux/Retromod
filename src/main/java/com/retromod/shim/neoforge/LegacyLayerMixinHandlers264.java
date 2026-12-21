/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/** Fits a 26.3 mixin handler on NeoForge's HUD layer manager to 26.4's methods, which dropped the delta tracker. */
public final class LegacyLayerMixinHandlers264 {

    /** Turned on by {@link LegacyNeoForgeGui264} on NeoForge 26.4. */
    public static final String FLAG = "layer-mixin-handlers-264";
    static final String LAYER_MANAGER = "net/neoforged/neoforge/client/gui/GuiLayerManager";
    // NeoForge 26.4.0.34's name for it, which a mixin names once the 26.4 step moved the class.
    static final String HUD_LAYER_MANAGER = "net/neoforged/neoforge/client/gui/HudLayerManager";
    static final Set<String> LAYER_MANAGERS = Set.of(LAYER_MANAGER, HUD_LAYER_MANAGER);
    // The manager's methods that took (graphics, tracker) on 26.3 and take only the graphics on 26.4.
    static final Set<String> TRACKED_METHODS = Set.of("render", "renderInner");
    private static final String GRAPHICS = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;";
    private static final String TRACKER = "Lnet/minecraft/client/DeltaTracker;";
    private static final String MINECRAFT = "net/minecraft/client/Minecraft";
    private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final String INJECT = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    private static final String CALLBACK_PREFIX = "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo";

    private LegacyLayerMixinHandlers264() {}

    /** Returns the class unchanged unless it is a mixin on the layer manager with a handler in the old shape. */
    public static byte[] apply(byte[] classBytes) {
        if (classBytes == null) return classBytes;
        String text = new String(classBytes, StandardCharsets.ISO_8859_1);
        if (!text.contains(TRACKER) || LAYER_MANAGERS.stream().noneMatch(name -> text.contains(name) || text.contains(name.replace('/', '.')))) {
            return classBytes;
        }
        ClassNode node = new ClassNode();
        new ClassReader(classBytes).accept(node, 0);
        if (!targetsLayerManager(node)) return classBytes;
        int changes = 0;
        for (MethodNode method : node.methods) {
            AnnotationNode inject = annotation(method, INJECT);
            if (inject != null && injectsTrackedMethod(inject) && takesOldArguments(method)) {
                dropTracker(method, inject);
                changes++;
            }
        }
        if (changes == 0) return classBytes;
        ClassWriter writer = new com.retromod.util.SafeClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    // The mixin names the manager by class or by its dotted name.
    private static boolean targetsLayerManager(ClassNode node) {
        List<AnnotationNode> annotations = new ArrayList<>();
        if (node.visibleAnnotations != null) annotations.addAll(node.visibleAnnotations);
        if (node.invisibleAnnotations != null) annotations.addAll(node.invisibleAnnotations);
        for (AnnotationNode annotation : annotations) {
            if (!MIXIN.equals(annotation.desc) || annotation.values == null) continue;
            for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
                if (!(annotation.values.get(i + 1) instanceof List<?> targets)) continue;
                for (Object target : targets) {
                    if (target instanceof Type type && LAYER_MANAGERS.contains(type.getInternalName())) return true;
                    if (target instanceof String name && LAYER_MANAGERS.contains(name.replace('.', '/'))) return true;
                }
            }
        }
        return false;
    }

    // Every selector names one of the manager's tracked methods, bare or with its 26.3 descriptor.
    private static boolean injectsTrackedMethod(AnnotationNode inject) {
        List<?> selectors = listValue(inject, "method");
        if (selectors == null || selectors.isEmpty()) return false;
        for (Object selector : selectors) {
            String text = String.valueOf(selector);
            int paren = text.indexOf('(');
            String name = paren < 0 ? text : text.substring(0, paren);
            if (!TRACKED_METHODS.contains(name)) return false;
            if (paren >= 0 && !text.substring(paren).startsWith("(" + GRAPHICS + TRACKER + ")")) return false;
        }
        return true;
    }

    // (graphics, tracker, callback, ...): the handler captured both of the old method's arguments.
    private static boolean takesOldArguments(MethodNode method) {
        Type[] args = Type.getArgumentTypes(method.desc);
        return args.length >= 3 && args[0].getDescriptor().equals(GRAPHICS) && args[1].getDescriptor().equals(TRACKER)
                && args[2].getDescriptor().startsWith(CALLBACK_PREFIX);
    }

    // The tracker leaves the descriptor; the handler reads the frame's tracker from Minecraft into a free local instead.
    private static void dropTracker(MethodNode method, AnnotationNode inject) {
        int base = (method.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
        int trackerSlot = base + 1;
        int freshSlot = method.maxLocals - 1;
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof VarInsnNode var) var.var = moved(var.var, trackerSlot, freshSlot);
            else if (insn instanceof IincInsnNode inc) inc.var = moved(inc.var, trackerSlot, freshSlot);
        }
        if (method.localVariables != null) {
            for (LocalVariableNode local : method.localVariables) local.index = moved(local.index, trackerSlot, freshSlot);
        }
        InsnList read = new InsnList();
        read.add(new MethodInsnNode(Opcodes.INVOKESTATIC, MINECRAFT, "getInstance", "()L" + MINECRAFT + ";", false));
        read.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, MINECRAFT, "getDeltaTracker", "()" + TRACKER, false));
        read.add(new VarInsnNode(Opcodes.ASTORE, freshSlot));
        method.instructions.insert(read);

        List<Type> args = new ArrayList<>(Arrays.asList(Type.getArgumentTypes(method.desc)));
        args.remove(1);
        method.desc = Type.getMethodDescriptor(Type.getReturnType(method.desc), args.toArray(new Type[0]));
        method.signature = null;
        method.parameters = null;
        method.visibleParameterAnnotations = withoutSecond(method.visibleParameterAnnotations);
        method.invisibleParameterAnnotations = withoutSecond(method.invisibleParameterAnnotations);
        method.visibleAnnotableParameterCount = 0;
        method.invisibleAnnotableParameterCount = 0;
        // A selector that spelled the 26.3 descriptor names the 26.4 one.
        List<Object> selectors = new ArrayList<>();
        for (Object selector : listValue(inject, "method")) {
            selectors.add(String.valueOf(selector).replace("(" + GRAPHICS + TRACKER + ")", "(" + GRAPHICS + ")"));
        }
        setValue(inject, "method", selectors);
    }

    // The tracker's slot moves to the free local; every later parameter and local moves down by one.
    private static int moved(int slot, int trackerSlot, int freshSlot) {
        if (slot == trackerSlot) return freshSlot;
        return slot > trackerSlot ? slot - 1 : slot;
    }

    @SuppressWarnings("unchecked")
    private static List<AnnotationNode>[] withoutSecond(List<AnnotationNode>[] annotations) {
        if (annotations == null || annotations.length < 2) return annotations;
        List<AnnotationNode>[] kept = new List[annotations.length - 1];
        kept[0] = annotations[0];
        System.arraycopy(annotations, 2, kept, 1, annotations.length - 2);
        return kept;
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

    private static List<?> listValue(AnnotationNode annotation, String key) {
        if (annotation.values == null) return null;
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i)) && annotation.values.get(i + 1) instanceof List<?> list) return list;
        }
        return null;
    }

    private static void setValue(AnnotationNode annotation, String key, Object value) {
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i))) {
                annotation.values.set(i + 1, value);
                return;
            }
        }
    }
}
