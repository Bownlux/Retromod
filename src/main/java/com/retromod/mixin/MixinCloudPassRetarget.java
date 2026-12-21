/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.FuzzyMethodResolver;
import com.retromod.util.RetromodLog;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Moves an old mixin's condition on 26.3's transparency-pass cloud draw onto 26.4's cloud pass, which draws them now. */
public final class MixinCloudPassRetarget {

    private static final Logger LOGGER = LoggerFactory.getLogger("retromod-mixin");

    static final String LEVEL_RENDERER = "net/minecraft/client/renderer/LevelRenderer";
    static final String CLOUD_RENDERER = "net/minecraft/client/renderer/CloudRenderer";
    static final String CLOUD_STATUS = "net/minecraft/client/CloudStatus";
    static final String RENDER_PASS = "com/mojang/renderpearl/api/commands/RenderPass";
    // 26.3 drew the clouds of each transparency stage with CloudRenderer.renderOit from LevelRenderer.executeOit.
    static final String OIT_ARGUMENTS = "L" + CLOUD_STATUS + ";Lnet/minecraft/client/renderer/oit/OitStage;"
            + "Lcom/mojang/renderpearl/api/textures/GpuTextureView;"
            + "Lnet/minecraft/client/renderer/oit/OitRenderPassProvider$Parameters;";
    static final String OLD_POINT = "L" + CLOUD_RENDERER + ";renderOit(" + OIT_ARGUMENTS + ")V";
    static final String OLD_METHOD = "executeOit";
    static final String OLD_HANDLER = "(L" + CLOUD_RENDERER + ";" + OIT_ARGUMENTS + ")Z";
    // 26.4 draws them once a frame with CloudRenderer.render in the cloud pass, which vanilla and NeoForge 26.4 both name
    // LevelRenderer.lambda$addCloudsPass$0, into a target it clears first, and blends that target into each stage.
    // Skipping that draw leaves the stages nothing to blend, as skipping 26.3's draws did.
    static final String DRAW = "(L" + CLOUD_STATUS + ";L" + RENDER_PASS + ";)V";
    static final String NEW_POINT = "L" + CLOUD_RENDERER + ";render" + DRAW;
    static final String CLOUD_PASS = "lambda$addCloudsPass$0";
    static final String CLOUD_PASS_DESC = "(Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;)V";
    static final String NEW_HANDLER = "(L" + CLOUD_RENDERER + ";L" + CLOUD_STATUS + ";L" + RENDER_PASS + ";)Z";

    private static final Set<String> WRAP_WITH_CONDITION = Set.of("Lcom/llamalad7/mixinextras/injector/WrapWithCondition;",
            "Lcom/llamalad7/mixinextras/injector/v2/WrapWithCondition;");
    private static final String AT = "Lorg/spongepowered/asm/mixin/injection/At;";
    // The stage, the depth view and the pass parameters 26.3 passed have no counterpart in 26.4's single draw.
    private static final int FIRST_DROPPED_SLOT = 3;
    private static final int DROPPED_SLOTS = 3;
    private static final int ADDED_SLOTS = 1;

    private MixinCloudPassRetarget() {}

    /** The mixin with each movable condition on the old cloud draw moved onto the cloud pass, or the same bytes. */
    public static byte[] apply(byte[] classBytes, FuzzyMethodResolver host) {
        return apply(classBytes, host, null);
    }

    /** As above; when {@code links} finds something the mixin's code would fail to load, the mixin stays as it was. */
    static byte[] apply(byte[] classBytes, FuzzyMethodResolver host, MixinLinkCheck links) {
        if (classBytes == null || host == null || !host.isIndexed()) return classBytes;
        // Only a mixin whose constant pool names the old draw can point at it.
        if (!new String(classBytes, StandardCharsets.ISO_8859_1).contains(OLD_POINT) || !hostMovedClouds(host)) return classBytes;
        ClassNode mixin = new ClassNode();
        try {
            new ClassReader(classBytes).accept(mixin, 0);
        } catch (RuntimeException unreadable) {
            return classBytes;
        }
        if ((mixin.access & Opcodes.ACC_INTERFACE) != 0 || !MixinMaterialRuleRepair.targets(mixin).contains(LEVEL_RENDERER)) {
            return classBytes;
        }
        List<MethodNode> moved = new ArrayList<>();
        for (MethodNode method : mixin.methods) {
            AnnotationNode wrap = wrapWithCondition(method);
            if (wrap != null && pointsAtOldDraw(wrap) && movable(method)) moved.add(method);
        }
        if (moved.isEmpty()) return classBytes;
        for (MethodNode handler : moved) move(handler);
        // The moved handler now runs, so the mixin's code must link on the host or it stays as it was.
        if (links != null && links.firstMissingOnHost(mixin) != null) return classBytes;
        // Only parameters the handler never reads went away and its frames name none of them, so they still hold.
        ClassWriter writer = new ClassWriter(0);
        mixin.accept(writer);
        LOGGER.debug(RetromodLog.DETAIL, "Moved {}'s transparency-stage cloud condition onto 26.4's cloud pass", mixin.name);
        return writer.toByteArray();
    }

    /** Whether the host draws clouds only in the cloud pass, as 26.4 does. */
    static boolean hostMovedClouds(FuzzyMethodResolver host) {
        return !host.hasMethodName(CLOUD_RENDERER, "renderOit") && host.hasMethod(CLOUD_RENDERER, "render", DRAW)
                && host.hasMethod(LEVEL_RENDERER, CLOUD_PASS, CLOUD_PASS_DESC);
    }

    private static AnnotationNode wrapWithCondition(MethodNode method) {
        for (String desc : WRAP_WITH_CONDITION) {
            AnnotationNode annotation = MixinMaterialRuleRepair.annotation(method, desc);
            if (annotation != null) return annotation;
        }
        return null;
    }

    /** A wrap whose every method selector is {@code executeOit} and whose one point is the old draw, with no slice. */
    private static boolean pointsAtOldDraw(AnnotationNode wrap) {
        List<?> methods = list(value(wrap, "method"));
        if (methods == null || methods.isEmpty() || value(wrap, "slice") != null || value(wrap, "target") != null) return false;
        for (Object selector : methods) {
            String text = String.valueOf(selector);
            if (!text.equals(OLD_METHOD) && !text.startsWith(OLD_METHOD + "(")) return false;
        }
        AnnotationNode point = point(wrap);
        if (point == null || !"INVOKE".equals(value(point, "value")) || !OLD_POINT.equals(value(point, "target"))) return false;
        // An ordinal, shift or slice picks among 26.3's calls, which the single 26.4 draw does not have.
        for (int i = 0; i + 1 < point.values.size(); i += 2) {
            String key = String.valueOf(point.values.get(i));
            if (!key.equals("value") && !key.equals("target") && !key.equals("remap")) return false;
        }
        return true;
    }

    /** An instance handler of exactly the old call's shape that reads none of the dropped arguments and only reads. */
    static boolean movable(MethodNode handler) {
        if ((handler.access & Opcodes.ACC_STATIC) != 0 || !OLD_HANDLER.equals(handler.desc)) return false;
        if (hasParameterAnnotations(handler.visibleParameterAnnotations)
                || hasParameterAnnotations(handler.invisibleParameterAnnotations)) {
            return false;
        }
        for (AbstractInsnNode insn : handler.instructions) {
            if (insn instanceof VarInsnNode var && dropped(var.var)) return false;
            if (insn instanceof IincInsnNode iinc && dropped(iinc.var)) return false;
            if (insn instanceof FrameNode frame && frame.type != Opcodes.F_SAME && frame.type != Opcodes.F_SAME1
                    && frame.type != Opcodes.F_APPEND && frame.type != Opcodes.F_CHOP) {
                return false;
            }
            // 26.3 asked it once per stage and 26.4 asks it once a frame, so it may have no effect but its answer.
            if (!readOnly(insn)) return false;
        }
        return true;
    }

    // Anything that calls, writes a field or an array, locks or throws has an effect beyond the answer.
    private static boolean readOnly(AbstractInsnNode insn) {
        int opcode = insn.getOpcode();
        return switch (insn.getType()) {
            case AbstractInsnNode.METHOD_INSN, AbstractInsnNode.INVOKE_DYNAMIC_INSN -> false;
            case AbstractInsnNode.FIELD_INSN -> opcode == Opcodes.GETFIELD || opcode == Opcodes.GETSTATIC;
            case AbstractInsnNode.INSN -> !(opcode >= Opcodes.IASTORE && opcode <= Opcodes.SASTORE)
                    && opcode != Opcodes.MONITORENTER && opcode != Opcodes.MONITOREXIT && opcode != Opcodes.ATHROW;
            default -> true;
        };
    }

    private static boolean dropped(int slot) {
        return slot >= FIRST_DROPPED_SLOT && slot < FIRST_DROPPED_SLOT + DROPPED_SLOTS;
    }

    private static boolean hasParameterAnnotations(List<AnnotationNode>[] annotations) {
        if (annotations == null) return false;
        for (List<AnnotationNode> list : annotations) {
            if (list != null && !list.isEmpty()) return true;
        }
        return false;
    }

    /** Retypes the handler to the new draw's arguments and points it at the cloud pass. */
    private static void move(MethodNode handler) {
        // The render pass takes the stage's slot; the handler's own locals move down by the two slots that went away.
        int shift = DROPPED_SLOTS - ADDED_SLOTS;
        for (AbstractInsnNode insn : handler.instructions) {
            if (insn instanceof VarInsnNode var && var.var >= FIRST_DROPPED_SLOT + DROPPED_SLOTS) var.var -= shift;
            else if (insn instanceof IincInsnNode iinc && iinc.var >= FIRST_DROPPED_SLOT + DROPPED_SLOTS) iinc.var -= shift;
        }
        if (handler.localVariables != null) {
            List<LocalVariableNode> kept = new ArrayList<>();
            for (LocalVariableNode local : handler.localVariables) {
                if (dropped(local.index)) continue;
                if (local.index >= FIRST_DROPPED_SLOT + DROPPED_SLOTS) local.index -= shift;
                kept.add(local);
            }
            handler.localVariables = kept;
        }
        handler.desc = NEW_HANDLER;
        handler.signature = null;
        // The optional parameter list and parameter annotation counts still describe the old five parameters.
        handler.parameters = null;
        handler.visibleParameterAnnotations = null;
        handler.invisibleParameterAnnotations = null;
        handler.visibleAnnotableParameterCount = 0;
        handler.invisibleAnnotableParameterCount = 0;
        handler.maxLocals = Math.max(FIRST_DROPPED_SLOT + ADDED_SLOTS, handler.maxLocals - shift);
        AnnotationNode wrap = wrapWithCondition(handler);
        put(wrap, "method", new ArrayList<>(List.of(CLOUD_PASS + CLOUD_PASS_DESC)));
        put(point(wrap), "target", NEW_POINT);
    }

    // A mixin jar may store the single point as one annotation or as a list of one.
    private static AnnotationNode point(AnnotationNode wrap) {
        Object at = value(wrap, "at");
        if (at instanceof List<?> points) at = points.size() == 1 ? points.get(0) : null;
        return at instanceof AnnotationNode point && AT.equals(point.desc) ? point : null;
    }

    private static List<?> list(Object value) {
        if (value instanceof List<?> items) return items;
        return value == null ? null : List.of(value);
    }

    private static Object value(AnnotationNode annotation, String key) {
        if (annotation.values == null) return null;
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
