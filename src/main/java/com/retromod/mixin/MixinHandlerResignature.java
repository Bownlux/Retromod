/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.TypeReference;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.LocalVariableAnnotationNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeAnnotationNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Repairs Mixin handlers when Minecraft adds a parameter that the handler does not need.
 *
 * <p>For example, Minecraft 1.21.5 changed
 * {@code LivingEntity.doHurtTarget(Entity)} to
 * {@code doHurtTarget(ServerLevel, Entity)}. An older handler still captures only the entity, so
 * Mixin no longer considers it a valid prefix. This class inserts the missing parameter and moves
 * the handler's local variable slots to match.
 *
 * <p>The curated repair is deliberately narrow. It only handles changes listed in
 * {@link #SIGNATURE_CHANGES}, skips parameters with semantic Mixin annotations such as
 * {@code @Local}, and lets the caller recompute stack frames. Ordinary annotations such as
 * {@code @Nullable} move with their parameter. If frame computation fails, the caller keeps the
 * original class bytes.
 *
 * <p>Bare method selectors need only the handler repair. Selectors that include a descriptor also
 * receive the new target descriptor.
 */
public final class MixinHandlerResignature {

    private static final Logger LOGGER = LoggerFactory.getLogger("retromod-mixin");

    private MixinHandlerResignature() {}

    /** A parameter and its zero-based position in the method descriptor. */
    public record ParamInsert(int paramIndex, String typeDescriptor) {}

    private static final String INJECT_DESC = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    private static final String CALLBACK_INFO = "org/spongepowered/asm/mixin/injection/callback/CallbackInfo";
    private static final String CALLBACK_INFO_RETURNABLE = "org/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable";

    /**
     * A known signature change and the old first parameter types that identify it.
     * {@code null} leaves the first parameter unrestricted.
     */
    private record SigChange(Set<String> acceptableFirstParams, List<ParamInsert> inserts,
            String minTargetVersion) {

        SigChange(Set<String> acceptableFirstParams, List<ParamInsert> inserts) {
            this(acceptableFirstParams, inserts, null);
        }

        /**
         * Whether this change has happened yet on the host being targeted.
         *
         * <p>The table sits behind a single 1.21.5 gate, but Minecraft keeps adding parameters in
         * later versions. A change introduced in 26.3 must not be applied on 26.2, where the old
         * signature is still the correct one.
         */
        boolean appliesToTarget() {
            if (minTargetVersion == null) return true;
            return com.retromod.core.RetromodVersion.compareMcVersions(
                    com.retromod.core.RetromodVersion.TARGET_MC_VERSION, minTargetVersion) >= 0;
        }
    }

    /** Known changes indexed by the bare Mojang method name. */
    private static final Map<String, SigChange> SIGNATURE_CHANGES = new HashMap<>();
    static {
        // Minecraft 1.21.5 added ServerLevel to many entity methods. These entries came from a
        // comparison of the official 1.21.1 mappings and the 26.2 jar. Methods with no old
        // parameters do not need a repair because an empty capture remains valid.
        ParamInsert serverLevel = new ParamInsert(0, "Lnet/minecraft/server/level/ServerLevel;");
        String damageSource = "Lnet/minecraft/world/damagesource/DamageSource;";
        String entity = "Lnet/minecraft/world/entity/Entity;";
        String itemStack = "Lnet/minecraft/world/item/ItemStack;";

        reg("doHurtTarget", serverLevel, entity);                              // #69
        reg("actuallyHurt", serverLevel, damageSource);
        reg("isInvulnerableTo", serverLevel, damageSource);
        reg("dropExperience", serverLevel, entity);
        reg("dropFromLootTable", serverLevel, damageSource);
        reg("triggerOnDeathMobEffects", serverLevel,
                "Lnet/minecraft/world/entity/Entity$RemovalReason;");
        reg("spawnAtLocation", serverLevel, itemStack, "Lnet/minecraft/world/level/ItemLike;");
        reg("pickUpItem", serverLevel, "Lnet/minecraft/world/entity/item/ItemEntity;",
                "Lnet/minecraft/world/entity/Mob;", "Lnet/minecraft/world/entity/monster/piglin/Piglin;");
        reg("wantsToPickUp", serverLevel, itemStack);
        reg("equipItemIfPossible", serverLevel, itemStack);
        reg("dropPreservedEquipment", serverLevel, "Ljava/util/function/Predicate;");
        reg("isPreventingPlayerRest", serverLevel, "Lnet/minecraft/world/entity/player/Player;");
        reg("tickLeash", serverLevel, entity);
        reg("playerDied", serverLevel, "Lnet/minecraft/world/entity/player/Player;");
        reg("handleAirSupply", serverLevel); // The old first parameter is a primitive.
        reg("onStopAttacking", serverLevel, "Lnet/minecraft/world/entity/animal/axolotl/Axolotl;");
        reg("hurtAndThrowTarget", serverLevel, "Lnet/minecraft/world/entity/LivingEntity;");
        reg("checkWalls", serverLevel, "Lnet/minecraft/world/phys/AABB;");
        reg("onCrystalDestroyed", serverLevel, "Lnet/minecraft/world/entity/boss/enderdragon/EndCrystal;");
        reg("onDestroyedBy", serverLevel, damageSource);

        // These MobEffect hooks came from scripts/harvest-serverlevel-prepend.py. Generic AI
        // methods are intentionally excluded because matching them by name would be too broad.
        String livingEntity = "Lnet/minecraft/world/entity/LivingEntity;";
        reg("applyEffectTick", serverLevel, livingEntity);
        reg("onMobHurt", serverLevel, livingEntity);
        reg("onMobRemoved", serverLevel, livingEntity);

        // Minecraft 26.3 added ServerLevel to LivingEntity.getVisibilityPercent. Found by diffing
        // the 26.2 and 26.3 jars; it is the only leading-parameter insertion in that jump on a
        // method mods actually hook. It is gated because the old signature is still correct on 26.2.
        SIGNATURE_CHANGES.put("getVisibilityPercent", new SigChange(
                Set.of(entity), List.of(serverLevel), "26.3"));

        // Minecraft 26.1 added a ResourceKey after the ninth captured parameter. Placing it before
        // CallbackInfo preserves the old body and rejects handlers that captured fewer parameters.
        SIGNATURE_CHANGES.put("tryGenerateStructure", new SigChange(
                Set.of("Lnet/minecraft/world/level/levelgen/structure/StructureSet$StructureSelectionEntry;"),
                List.of(new ParamInsert(9, "Lnet/minecraft/resources/ResourceKey;"))));
    }

    /** Registers a change and the old first parameter types that identify it. */
    private static void reg(String name, ParamInsert insert, String... acceptableFirstParams) {
        SIGNATURE_CHANGES.put(name, new SigChange(Set.of(acceptableFirstParams), List.of(insert)));
    }

    /**
     * Registers a change without restricting its old first parameter.
     * Tests and external callers use this form.
     */
    public static void register(String targetMethodName, ParamInsert... inserts) {
        SIGNATURE_CHANGES.put(targetMethodName, new SigChange(null, List.of(inserts)));
    }

    /**
     * The parameter insertions for the target of {@code method}'s {@code @Inject}, or {@code null}
     * if the method is not an {@code @Inject} or its target has no known signature change.
     */
    static List<ParamInsert> injectSignatureChange(MethodNode method) {
        AnnotationNode inject = annotationOf(method, INJECT_DESC);
        if (inject == null || inject.values == null) return null;
        for (int i = 0; i + 1 < inject.values.size(); i += 2) {
            if (!"method".equals(inject.values.get(i))) continue;
            Object v = inject.values.get(i + 1);
            List<String> targets = new ArrayList<>();
            if (v instanceof List<?> l) { for (Object o : l) if (o instanceof String s) targets.add(s); }
            else if (v instanceof String s) targets.add(s);
            for (String t : targets) {
                SigChange sc = SIGNATURE_CHANGES.get(bareName(t));
                if (sc == null || !sc.appliesToTarget()) continue;
                // Owner guard: skip a bare-name match whose captured params show the handler is
                // targeting a same-named but UNCHANGED method on another class.
                if (sc.acceptableFirstParams() != null
                        && !firstCapturedParamMatches(method, sc.acceptableFirstParams())) {
                    continue;
                }
                return sc.inserts();
            }
        }
        return null;
    }

    /**
     * Checks the first captured parameter when it has a Mojang Minecraft type.
     * Other types do not provide enough information for a safe check.
     */
    private static boolean firstCapturedParamMatches(MethodNode method, Set<String> acceptable) {
        Type[] args = Type.getArgumentTypes(method.desc);
        int cb = callbackIndex(args);
        if (cb <= 0) return true;
        Type first = args[0];
        if (first.getSort() != Type.OBJECT) return true;
        String desc = mojangDescriptor(first.getDescriptor());
        if (!isMojangMcType(desc)) return true;
        return acceptable.contains(desc);
    }

    /**
     * The Mojang form of an intermediary class descriptor. A Fabric handler still has intermediary
     * parameter types when its remapped selector is matched here, so a 1.21.11 handler that already
     * takes {@code class_3218} (ServerLevel) first would otherwise pass the old-signature check and
     * get a second ServerLevel. An unmapped name comes back unchanged and is not checked.
     */
    private static String mojangDescriptor(String descriptor) {
        if (!descriptor.startsWith("Lnet/minecraft/class_")) return descriptor;
        String internal = descriptor.substring(1, descriptor.length() - 1);
        String mapped = com.retromod.mapping.IntermediaryToMojangMapper.getInstance().mapClass(internal);
        return "L" + mapped + ";";
    }

    /** Returns whether a descriptor uses a Mojang Minecraft class name. */
    private static boolean isMojangMcType(String descriptor) {
        return descriptor.startsWith("Lnet/minecraft/") && !descriptor.contains("/class_");
    }

    /**
     * Returns whether an {@code @Inject} handler captures a target parameter before its callback.
     */
    private static boolean injectHandlerCapturesParams(MethodNode method) {
        if (method.desc == null) return false;
        return callbackIndex(Type.getArgumentTypes(method.desc)) > 0;
    }

    /** Finds the callback parameter in a handler descriptor. */
    static int callbackIndex(Type[] args) {
        for (int i = 0; i < args.length; i++) {
            if (args[i].getSort() == Type.OBJECT) {
                String in = args[i].getInternalName();
                if (CALLBACK_INFO.equals(in) || CALLBACK_INFO_RETURNABLE.equals(in)) return i;
            }
        }
        return -1;
    }

    private static AnnotationNode annotationOf(MethodNode m, String desc) {
        for (List<AnnotationNode> anns : List.of(
                m.visibleAnnotations != null ? m.visibleAnnotations : List.<AnnotationNode>of(),
                m.invisibleAnnotations != null ? m.invisibleAnnotations : List.<AnnotationNode>of())) {
            for (AnnotationNode a : anns) if (desc.equals(a.desc)) return a;
        }
        return null;
    }

    /** Extracts the bare method name from a Mixin selector. */
    static String bareName(String selector) {
        String s = selector;
        int paren = s.indexOf('(');
        if (paren >= 0) s = s.substring(0, paren);
        int semi = s.lastIndexOf(';');
        if (semi >= 0) s = s.substring(semi + 1);
        return s;
    }

    /**
     * Adds parameters to an {@code @Inject} handler and moves its local variable slots.
     * Returns {@code false} without changing unsupported handlers.
     */
    static boolean insertParams(MethodNode handler, List<ParamInsert> inserts) {
        if (inserts == null || inserts.isEmpty() || handler.desc == null) return false;

        Type[] args = Type.getArgumentTypes(handler.desc);
        Type ret = Type.getReturnType(handler.desc);

        int cbIndex = callbackIndex(args);
        if (cbIndex < 0) return false;

        for (ParamInsert ins : inserts) {
            if (ins.paramIndex() < 0 || ins.paramIndex() > cbIndex) return false;
        }
        // A handler with no captured target parameters is already a valid prefix. Adding a
        // parameter would change its meaning.
        if (cbIndex < 1) return false;

        if (hasUnsafeParamAnnotations(handler, inserts)) return false;

        if (!insertRawParams(handler, inserts)) return false;

        // A descriptor-qualified selector must follow the handler to the new target signature.
        rewriteInjectSelectors(handler);
        return true;
    }

    /**
     * Performs an already validated insertion. The caller must recompute stack frames afterward.
     */
    static boolean insertRawParams(MethodNode handler, List<ParamInsert> inserts) {
        if (inserts == null || inserts.isEmpty() || handler.desc == null) return false;
        Type[] args = Type.getArgumentTypes(handler.desc);
        Type ret = Type.getReturnType(handler.desc);
        for (ParamInsert ins : inserts) {
            if (ins.paramIndex() < 0 || ins.paramIndex() > args.length) return false;
        }

        boolean isStatic = (handler.access & Opcodes.ACC_STATIC) != 0;
        int[] paramSlot = new int[args.length + 1];
        paramSlot[0] = isStatic ? 0 : 1;
        for (int i = 0; i < args.length; i++) paramSlot[i + 1] = paramSlot[i] + args[i].getSize();

        List<ParamInsert> sorted = new ArrayList<>(inserts);
        sorted.sort(Comparator.comparingInt(ParamInsert::paramIndex));
        int[] insSlot = new int[sorted.size()], insWidth = new int[sorted.size()];
        for (int k = 0; k < sorted.size(); k++) {
            insSlot[k] = paramSlot[sorted.get(k).paramIndex()];
            insWidth[k] = Type.getType(sorted.get(k).typeDescriptor()).getSize();
        }

        // Existing frames describe the old slot layout, so the caller must rebuild them.
        List<AbstractInsnNode> frames = new ArrayList<>();
        for (AbstractInsnNode insn = handler.instructions.getFirst(); insn != null; insn = insn.getNext()) {
            if (insn instanceof VarInsnNode v) v.var += shiftFor(v.var, insSlot, insWidth);
            else if (insn instanceof IincInsnNode ii) ii.var += shiftFor(ii.var, insSlot, insWidth);
            else if (insn instanceof FrameNode) frames.add(insn);
        }
        for (AbstractInsnNode f : frames) handler.instructions.remove(f);
        if (handler.localVariables != null) {
            for (LocalVariableNode lv : handler.localVariables) lv.index += shiftFor(lv.index, insSlot, insWidth);
        }
        shiftLocalVariableAnnotations(handler.visibleLocalVariableAnnotations, insSlot, insWidth);
        shiftLocalVariableAnnotations(handler.invisibleLocalVariableAnnotations, insSlot, insWidth);
        // A @Local capture indexes the target's local variable table, which the same insertion moved.
        MixinLocalSlotRepair.shiftCapturedIndices(handler, insSlot, insWidth, paramSlot[0]);

        // Insert from the end so each earlier index remains valid.
        List<Type> newArgs = new ArrayList<>(Arrays.asList(args));
        for (int k = sorted.size() - 1; k >= 0; k--) {
            newArgs.add(sorted.get(k).paramIndex(), Type.getType(sorted.get(k).typeDescriptor()));
        }
        handler.visibleParameterAnnotations = shiftParameterAnnotations(
                handler.visibleParameterAnnotations, args.length, sorted);
        handler.invisibleParameterAnnotations = shiftParameterAnnotations(
                handler.invisibleParameterAnnotations, args.length, sorted);
        if (handler.visibleParameterAnnotations != null) {
            handler.visibleAnnotableParameterCount = newArgs.size();
        }
        if (handler.invisibleParameterAnnotations != null) {
            handler.invisibleAnnotableParameterCount = newArgs.size();
        }
        shiftFormalParameterTypeAnnotations(handler.visibleTypeAnnotations, sorted);
        shiftFormalParameterTypeAnnotations(handler.invisibleTypeAnnotations, sorted);
        handler.desc = Type.getMethodDescriptor(ret, newArgs.toArray(new Type[0]));

        // These optional attributes still describe the old parameter list.
        handler.parameters = null;
        handler.signature = null;
        int totalWidth = 0;
        for (int width : insWidth) {
            totalWidth += width;
        }
        handler.maxLocals += totalWidth;
        return true;
    }

    /** Updates descriptor-qualified {@code @Inject} selectors after a handler repair. */
    private static void rewriteInjectSelectors(MethodNode handler) {
        AnnotationNode inject = annotationOf(handler, INJECT_DESC);
        if (inject == null || inject.values == null) return;
        for (int i = 0; i + 1 < inject.values.size(); i += 2) {
            if (!"method".equals(inject.values.get(i))) continue;
            Object v = inject.values.get(i + 1);
            if (v instanceof List) {
                @SuppressWarnings("unchecked")
                List<Object> l = (List<Object>) v;
                for (int j = 0; j < l.size(); j++) {
                    if (l.get(j) instanceof String s) {
                        String r = rewriteSelectorDescriptor(s);
                        if (r != null) l.set(j, r);
                    }
                }
            } else if (v instanceof String s) {
                String r = rewriteSelectorDescriptor(s);
                if (r != null) inject.values.set(i + 1, r);
            }
        }
    }

    /**
     * Updates a selector for a known signature change.
     * Returns {@code null} when the selector cannot be identified safely.
     */
    static String rewriteSelectorDescriptor(String selector) {
        int paren = selector.indexOf('(');
        if (paren < 0) return null;
        SigChange sc = SIGNATURE_CHANGES.get(bareName(selector));
        if (sc != null && !sc.appliesToTarget()) sc = null;
        if (sc == null) return null;
        List<ParamInsert> inserts = sc.inserts();
        String head = selector.substring(0, paren);
        // The table describes Minecraft methods. A mod can use the same method name and old
        // descriptor for its own class, but that method must not be rewritten.
        int semi = head.lastIndexOf(';');
        if (semi >= 0) {
            String owner = head.substring(0, semi);
            if (!owner.startsWith("Lnet/minecraft/")) return null;
        }
        String methodDesc = selector.substring(paren);
        Type[] args;
        Type ret;
        try {
            args = Type.getArgumentTypes(methodDesc);
            ret = Type.getReturnType(methodDesc);
        } catch (RuntimeException e) {
            return null;
        }
        // A parameter already present at an insertion point means this selector is up to date.
        for (ParamInsert ins : inserts) {
            int idx = ins.paramIndex();
            if (idx < args.length && args[idx].getDescriptor().equals(ins.typeDescriptor())) {
                return null;
            }
        }
        // The old first parameter separates this method from unrelated methods with the same name.
        Set<String> acceptable = sc.acceptableFirstParams();
        if (acceptable != null && !acceptable.isEmpty()) {
            if (args.length == 0 || !acceptable.contains(args[0].getDescriptor())) {
                return null;
            }
        }
        List<Type> newArgs = new ArrayList<>(Arrays.asList(args));
        List<ParamInsert> sorted = new ArrayList<>(inserts);
        sorted.sort(Comparator.comparingInt(ParamInsert::paramIndex));
        for (int k = sorted.size() - 1; k >= 0; k--) {
            int idx = sorted.get(k).paramIndex();
            if (idx < 0 || idx > newArgs.size()) return null;
            newArgs.add(idx, Type.getType(sorted.get(k).typeDescriptor()));
        }
        return head + Type.getMethodDescriptor(ret, newArgs.toArray(new Type[0]));
    }

    /**
     * Injectors whose handlers do not mirror the {@code @At} call parameters.
     * Their targets can be updated without changing the handler descriptor.
     */
    private static final Set<String> AT_DRIFT_SAFE = Set.of(
            "Lorg/spongepowered/asm/mixin/injection/Inject;",
            "Lcom/llamalad7/mixinextras/injector/ModifyReturnValue;",
            "Lcom/llamalad7/mixinextras/injector/ModifyExpressionValue;");

    /**
     * Repairs known selector changes in an injector annotation and its nested injection points.
     */
    public static boolean rewriteAnnotationDrift(MethodNode method) {
        boolean modified = false;
        for (List<AnnotationNode> anns : List.of(
                method.visibleAnnotations != null ? method.visibleAnnotations : List.<AnnotationNode>of(),
                method.invisibleAnnotations != null ? method.invisibleAnnotations : List.<AnnotationNode>of())) {
            for (AnnotationNode a : anns) {
                if (a.desc != null && (a.desc.startsWith("Lorg/spongepowered/asm/mixin/injection/")
                        || a.desc.startsWith("Lcom/llamalad7/mixinextras/"))) {
                    // A parameter-capturing @Inject is updated by insertParams. Updating it here
                    // could leave a new selector on a handler that insertParams later rejects.
                    boolean skipTopLevel = INJECT_DESC.equals(a.desc) && injectHandlerCapturesParams(method);
                    modified |= driftWalk(a, AT_DRIFT_SAFE.contains(a.desc), false, skipTopLevel);
                }
            }
        }
        return modified;
    }

    /** Walks an injector annotation and updates selectors that are safe for its handler shape. */
    private static boolean driftWalk(AnnotationNode a, boolean allowAtRewrite, boolean insideAt,
                                     boolean skipTopLevelSelector) {
        if (a.values == null) return false;
        boolean modified = false;
        for (int i = 0; i + 1 < a.values.size(); i += 2) {
            String key = (String) a.values.get(i);
            Object v = a.values.get(i + 1);
            // A nested @At target describes a call. A top-level target describes the method that
            // contains the injection point.
            boolean selectorKey = ("method".equals(key) || "target".equals(key))
                    && (insideAt ? allowAtRewrite : !skipTopLevelSelector);
            if (selectorKey && v instanceof String s) {
                String r = rewriteSelectorDescriptor(s);
                if (r != null) { a.values.set(i + 1, r); modified = true; }
            } else if (v instanceof List<?> l) {
                List<Object> list = castList(l);
                for (int j = 0; j < list.size(); j++) {
                    Object o = list.get(j);
                    if (selectorKey && o instanceof String s) {
                        String r = rewriteSelectorDescriptor(s);
                        if (r != null) { list.set(j, r); modified = true; }
                    } else if (o instanceof AnnotationNode nested) {
                        modified |= driftWalk(nested, allowAtRewrite, insideAt || isAtNode(nested), skipTopLevelSelector);
                    }
                }
            } else if (v instanceof AnnotationNode nested) {
                modified |= driftWalk(nested, allowAtRewrite, insideAt || isAtNode(nested), skipTopLevelSelector);
            }
        }
        return modified;
    }

    private static boolean isAtNode(AnnotationNode a) {
        return "Lorg/spongepowered/asm/mixin/injection/At;".equals(a.desc);
    }

    /** Injectors whose handlers mirror the target call parameters. */
    private static final Set<String> CALL_MIRRORING = Set.of(
            "Lorg/spongepowered/asm/mixin/injection/Redirect;",
            "Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;");

    /**
     * A repair found during a read-only scan.
     * The caller applies it while rebuilding frames and keeps the original bytes on failure.
     */
    interface DriftRepair {
        boolean apply();
    }

    /** A target and handler repair for {@code @Redirect} or {@code @WrapOperation}. */
    record RedirectDrift(MethodNode handler, AnnotationNode at, int valueIndex,
                         String newTarget, List<ParamInsert> handlerInserts,
                         MixinForwardedArguments.Plan forwarding) implements DriftRepair {

        /** Applies the handler change before exposing the new target selector. */
        @Override
        public boolean apply() {
            if (!insertRawParams(handler, handlerInserts)) return false;
            // The handler hands the new arguments on to the call it wraps or makes itself.
            forwarding.apply(handler);
            at.values.set(valueIndex, newTarget);
            return true;
        }
    }

    /**
     * An {@code @Overwrite} repair for a Minecraft method whose descriptor changed.
     * The inserted parameter remains unused by the old method body.
     */
    record OverwriteDrift(MethodNode method, List<ParamInsert> inserts) implements DriftRepair {
        @Override
        public boolean apply() {
            return insertRawParams(method, inserts);
        }
    }

    private static final String OVERWRITE_DESC = "Lorg/spongepowered/asm/mixin/Overwrite;";

    /** Finds an {@code @Overwrite} that still has a known old descriptor. */
    static List<DriftRepair> detectOverwriteDrift(MethodNode method) {
        AnnotationNode ow = annotationOf(method, OVERWRITE_DESC);
        if (ow == null) return List.of();
        SigChange sc = SIGNATURE_CHANGES.get(method.name);
        if (sc != null && !sc.appliesToTarget()) sc = null;
        if (sc == null) return List.of();
        Set<String> acceptable = sc.acceptableFirstParams();
        if (acceptable == null || acceptable.isEmpty()) return List.of();
        Type[] args = Type.getArgumentTypes(method.desc);
        if (args.length == 0 || !acceptable.contains(args[0].getDescriptor())) return List.of();
        for (ParamInsert ins : sc.inserts()) {
            int idx = ins.paramIndex();
            if (idx < args.length && args[idx].getDescriptor().equals(ins.typeDescriptor())) return List.of();
        }
        if (hasUnsafeParamAnnotations(method)) return List.of();
        return List.of(new OverwriteDrift(method, sc.inserts()));
    }

    /**
     * Finds {@code @Redirect} and {@code @WrapOperation} call sites with a known old descriptor.
     * Ambiguous handler shapes and annotated parameters are left alone.
     */
    static List<RedirectDrift> detectRedirectDrift(String mixinClass, MethodNode method) {
        List<RedirectDrift> out = new ArrayList<>();
        for (List<AnnotationNode> anns : List.of(
                method.visibleAnnotations != null ? method.visibleAnnotations : List.<AnnotationNode>of(),
                method.invisibleAnnotations != null ? method.invisibleAnnotations : List.<AnnotationNode>of())) {
            for (AnnotationNode a : anns) {
                if (!CALL_MIRRORING.contains(a.desc) || a.values == null) continue;
                for (int i = 0; i + 1 < a.values.size(); i += 2) {
                    if (!"at".equals(a.values.get(i))) continue;
                    Object v = a.values.get(i + 1);
                    List<AnnotationNode> ats = new ArrayList<>();
                    if (v instanceof AnnotationNode one) ats.add(one);
                    else if (v instanceof List<?> l) { for (Object o : l) if (o instanceof AnnotationNode n) ats.add(n); }
                    // These injectors normally have one @At. Stopping after the first match also
                    // prevents an unusual annotation from inserting the same parameter twice.
                    for (AnnotationNode at : ats) {
                        RedirectDrift d = detectOneAt(mixinClass, method, a.desc, at);
                        if (d != null) { out.add(d); break; }
                    }
                }
            }
        }
        return out;
    }

    private static RedirectDrift detectOneAt(String mixinClass, MethodNode handler, String injectorDesc, AnnotationNode at) {
        if (at.values == null) return null;
        for (int j = 0; j + 1 < at.values.size(); j += 2) {
            if (!"target".equals(at.values.get(j)) || !(at.values.get(j + 1) instanceof String target)) continue;
            String newTarget = rewriteSelectorDescriptor(target);
            if (newTarget == null) return null;
            SigChange sc = SIGNATURE_CHANGES.get(bareName(target));
            if (sc != null && !sc.appliesToTarget()) sc = null;
            if (sc == null) return null;
            // A virtual handler starts with the receiver. A static handler starts with call args.
            int paren = target.indexOf('(');
            String head = target.substring(0, paren);
            int semi = head.lastIndexOf(';');
            String ownerDesc = semi >= 0 ? head.substring(0, semi + 1) : null;
            Type[] oldArgs;
            try {
                oldArgs = Type.getArgumentTypes(target.substring(paren));
            } catch (RuntimeException e) {
                return null;
            }
            Type[] hArgs = Type.getArgumentTypes(handler.desc);
            int receiverOffset;
            if (ownerDesc != null && hArgs.length >= 1 + oldArgs.length
                    && hArgs[0].getDescriptor().equals(ownerDesc)
                    && argsMatch(hArgs, 1, oldArgs)) {
                receiverOffset = 1;
            } else if (hArgs.length >= oldArgs.length && argsMatch(hArgs, 0, oldArgs)) {
                receiverOffset = 0;
            } else {
                return null;
            }
            if (hasUnsafeParamAnnotations(handler)) return null;
            List<ParamInsert> shifted = new ArrayList<>();
            for (ParamInsert ins : sc.inserts()) {
                shifted.add(new ParamInsert(ins.paramIndex() + receiverOffset, ins.typeDescriptor()));
            }
            // A body that cannot be shown to pass the new arguments on keeps the old point, which then finds nothing.
            String owner = ownerDesc == null ? null : ownerDesc.substring(1, ownerDesc.length() - 1);
            String name = head.substring(semi + 1);
            MixinForwardedArguments.Plan forwarding = MixinForwardedArguments.plan(handler, injectorDesc,
                    owner, name, target.substring(paren), newTarget.substring(newTarget.indexOf('(')), receiverOffset, shifted);
            if (forwarding == null) {
                LOGGER.debug("Declined curated Mixin repair for {}.{}{}: its code cannot be shown to hand on the new "
                        + "arguments of {}, so its point stays on the old call", mixinClass, handler.name, handler.desc, newTarget);
                return null;
            }
            return new RedirectDrift(handler, at, j + 1, newTarget, shifted, forwarding);
        }
        return null;
    }

    private static boolean argsMatch(Type[] handlerArgs, int offset, Type[] callArgs) {
        for (int i = 0; i < callArgs.length; i++) {
            if (!handlerArgs[offset + i].getDescriptor().equals(callArgs[i].getDescriptor())) return false;
        }
        return true;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> castList(List<?> l) {
        return (List<Object>) l;
    }

    /**
     * Whether a handler carries parameter metadata whose meaning cannot be preserved by moving the
     * annotated parameter. Ordinary nullability and type-use annotations move with the original
     * parameter. Mixin capture annotations are semantic, so those handlers remain manual-only.
     */
    /**
     * The same check for a repair whose inserted parameters are already known. A MixinExtras
     * {@code @Local} is allowed through when {@link MixinLocalSlotRepair} can prove the capture
     * still selects one variable; every other Mixin parameter annotation stays manual-only.
     */
    static boolean hasUnsafeParamAnnotations(MethodNode method, List<ParamInsert> inserts) {
        if (!hasUnsafeParamAnnotations(method)) return false;
        if (!onlyUnsafeAnnotationIsLocalCapture(method)) return true;
        return !MixinLocalSlotRepair.canRepair(method, inserts);
    }

    /** Whether {@code @Local} is the only semantic Mixin annotation on the parameters. */
    private static boolean onlyUnsafeAnnotationIsLocalCapture(MethodNode method) {
        int parameterCount;
        try {
            parameterCount = Type.getArgumentTypes(method.desc).length;
        } catch (RuntimeException e) {
            return false;
        }
        return onlyLocalCaptures(method.visibleParameterAnnotations, parameterCount)
                && onlyLocalCaptures(method.invisibleParameterAnnotations, parameterCount);
    }

    private static boolean onlyLocalCaptures(
            List<AnnotationNode>[] annotations, int parameterCount) {
        if (annotations == null) return true;
        if (annotations.length != parameterCount) return false;
        for (List<AnnotationNode> parameter : annotations) {
            if (parameter == null) continue;
            for (AnnotationNode annotation : parameter) {
                String desc = annotation.desc;
                if (desc == null) continue;
                boolean semantic = desc.startsWith("Lorg/spongepowered/asm/mixin/")
                        || desc.startsWith("Lcom/llamalad7/mixinextras/");
                if (semantic && !MixinLocalSlotRepair.isLocal(annotation)) return false;
            }
        }
        return true;
    }

    static boolean hasUnsafeParamAnnotations(MethodNode method) {
        int parameterCount;
        try {
            parameterCount = Type.getArgumentTypes(method.desc).length;
        } catch (RuntimeException e) {
            return true;
        }
        return hasUnsafeParamAnnotations(method.visibleParameterAnnotations, parameterCount)
                || hasUnsafeParamAnnotations(method.invisibleParameterAnnotations, parameterCount);
    }

    private static boolean hasUnsafeParamAnnotations(
            List<AnnotationNode>[] annotations, int parameterCount) {
        if (annotations == null) return false;
        // An abbreviated annotable-parameter table needs synthetic-parameter accounting that a
        // general Mixin handler cannot infer. Leave it unchanged rather than move metadata wrong.
        if (annotations.length != parameterCount) return true;
        for (List<AnnotationNode> parameter : annotations) {
            if (parameter == null) continue;
            for (AnnotationNode annotation : parameter) {
                String desc = annotation.desc;
                if (desc != null && (desc.startsWith("Lorg/spongepowered/asm/mixin/")
                        || desc.startsWith("Lcom/llamalad7/mixinextras/"))) {
                    return true;
                }
            }
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private static List<AnnotationNode>[] shiftParameterAnnotations(
            List<AnnotationNode>[] annotations, int oldCount, List<ParamInsert> inserts) {
        if (annotations == null) return null;
        if (annotations.length != oldCount) return annotations;
        List<AnnotationNode>[] shifted = (List<AnnotationNode>[]) new List<?>[
                oldCount + inserts.size()];
        for (int oldIndex = 0; oldIndex < annotations.length; oldIndex++) {
            int newIndex = oldIndex;
            for (ParamInsert insert : inserts) {
                if (insert.paramIndex() <= oldIndex) newIndex++;
            }
            shifted[newIndex] = annotations[oldIndex];
        }
        return shifted;
    }

    private static void shiftFormalParameterTypeAnnotations(
            List<TypeAnnotationNode> annotations, List<ParamInsert> inserts) {
        if (annotations == null) return;
        for (TypeAnnotationNode annotation : annotations) {
            TypeReference reference = new TypeReference(annotation.typeRef);
            if (reference.getSort() != TypeReference.METHOD_FORMAL_PARAMETER) continue;
            int oldIndex = reference.getFormalParameterIndex();
            int newIndex = oldIndex;
            for (ParamInsert insert : inserts) {
                if (insert.paramIndex() <= oldIndex) newIndex++;
            }
            annotation.typeRef = TypeReference.newFormalParameterReference(newIndex).getValue();
        }
    }

    private static void shiftLocalVariableAnnotations(
            List<LocalVariableAnnotationNode> annotations, int[] slots, int[] widths) {
        if (annotations == null) return;
        for (LocalVariableAnnotationNode annotation : annotations) {
            for (int i = 0; i < annotation.index.size(); i++) {
                int oldSlot = annotation.index.get(i);
                annotation.index.set(i, oldSlot + shiftFor(oldSlot, slots, widths));
            }
        }
    }

    /** Counts how many local variable slots an insertion moves this slot by. */
    private static int shiftFor(int slot, int[] insSlot, int[] insWidth) {
        int sh = 0;
        for (int k = 0; k < insSlot.length; k++) if (insSlot[k] <= slot) sh += insWidth[k];
        return sh;
    }
}
