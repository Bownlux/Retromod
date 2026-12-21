/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.FuzzyMethodResolver;
import com.retromod.util.RetromodLog;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * Repairs Mixin targets from exact facts in the current Minecraft JAR.
 *
 * <p>This is deliberately not a fuzzy symbol guesser. A target is changed only when its owner and
 * name identify one current declaration and the descriptor change has a handler-safe shape. The
 * first supported shape is parameter addition: the old arguments must remain an ordered
 * subsequence, the return type must stay unchanged, and no competing overload may fit. A
 * zero-capture {@code @Inject} at HEAD, TAIL, or RETURN may also follow a unique same-name method
 * through a wider parameter refactor because its handler never observes those parameters.
 *
 * <p>Namespace conversion and registered redirects run before this class. This pass therefore sees
 * final Mojang names and can check its answer against the host JAR instead of maintaining another
 * per-version method list.
 */
public final class AutomaticMixinTranslator {

    private static final Logger LOGGER = LoggerFactory.getLogger("retromod-mixin-auto");

    private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final String INJECT = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    private static final String REDIRECT = "Lorg/spongepowered/asm/mixin/injection/Redirect;";
    private static final String OVERWRITE = "Lorg/spongepowered/asm/mixin/Overwrite;";
    private static final String INVOKER = "Lorg/spongepowered/asm/mixin/gen/Invoker;";
    private static final String AT = "Lorg/spongepowered/asm/mixin/injection/At;";
    private static final String MODIFY_RETURN =
            "Lcom/llamalad7/mixinextras/injector/ModifyReturnValue;";
    private static final String MODIFY_EXPRESSION =
            "Lcom/llamalad7/mixinextras/injector/ModifyExpressionValue;";
    private static final String WRAP_OPERATION =
            "Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;";
    private static final Set<String> INJECTOR_ANNOTATIONS = Set.of(
            INJECT,
            REDIRECT,
            "Lorg/spongepowered/asm/mixin/injection/ModifyArg;",
            "Lorg/spongepowered/asm/mixin/injection/ModifyArgs;",
            "Lorg/spongepowered/asm/mixin/injection/ModifyConstant;",
            "Lorg/spongepowered/asm/mixin/injection/ModifyVariable;",
            MODIFY_RETURN,
            MODIFY_EXPRESSION,
            "Lcom/llamalad7/mixinextras/injector/ModifyReceiver;",
            "Lcom/llamalad7/mixinextras/injector/WrapWithCondition;",
            "Lcom/llamalad7/mixinextras/injector/v2/WrapWithCondition;",
            "Lcom/llamalad7/mixinextras/injector/wrapmethod/WrapMethod;",
            WRAP_OPERATION);
    private static final String CALLBACK_INFO =
            "org/spongepowered/asm/mixin/injection/callback/CallbackInfo";
    private static final String CALLBACK_INFO_RETURNABLE =
            "org/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable";

    /** A small cap keeps accidental long-descriptor subsequence matches out of auto-apply. */
    private static final int MAX_INSERTED_PARAMETERS = 3;

    private static final Set<String> SELECTOR_ONLY_AT_INJECTORS = Set.of(
            INJECT, MODIFY_RETURN, MODIFY_EXPRESSION);
    private static final Set<String> ZERO_CAPTURE_POINTS = Set.of("HEAD", "TAIL", "RETURN");

    private final FuzzyMethodResolver targetMethods;
    /** The host's classes with their code, which prove the call a repair moves to is made where the mixin injects. */
    private final Function<String, ClassNode> hostCode;

    public AutomaticMixinTranslator(FuzzyMethodResolver targetMethods) {
        // With the local variable tables, which show the locals a handler captures by name.
        this(targetMethods, ClassResourceInspector::readWithLocals);
    }

    AutomaticMixinTranslator(FuzzyMethodResolver targetMethods, Function<String, ClassNode> hostCode) {
        this.targetMethods = targetMethods;
        this.hostCode = hostCode;
    }

    /** Whether the target Minecraft method index is ready for exact decisions. */
    public boolean isAvailable() {
        return targetMethods != null && targetMethods.isIndexed();
    }

    /** A resource selector change proven against one exact host declaration. */
    public record ResourceSelectorRepair(String replacement, String targetOwner,
            String oldTargetDescriptor, String newTargetDescriptor, int targetAccess,
            List<MixinHandlerResignature.ParamInsert> insertions) {
        public ResourceSelectorRepair {
            insertions = List.copyOf(insertions);
        }

        /** The method name of the call or target, which a call-mirroring handler's own calls of it are matched by. */
        public String targetName() {
            ParsedSelector parsed = ParsedSelector.parse(replacement);
            return parsed == null ? null : parsed.name();
        }
    }

    /** Plans a resource repair while retaining the facts needed to repair its Mixin handler. */
    public Optional<ResourceSelectorRepair> planResourceSelector(String selectorText) {
        if (!isAvailable() || selectorText == null) return Optional.empty();
        ParsedSelector selector = ParsedSelector.parse(selectorText);
        if (selector == null || selector.owner() == null) return Optional.empty();

        MethodChange added = resolveAddedParameters(
                selector.owner(), selector.name(), selector.descriptor(),
                targetMethods.getMethodsInHierarchy(selector.owner()));
        if (added == null) return Optional.empty();
        return Optional.of(new ResourceSelectorRepair(
                selector.withMethod(added.name(), added.descriptor()),
                selector.owner(), selector.descriptor(), added.descriptor(),
                added.access(), added.inserts()));
    }

    /**
     * Repairs one owner-qualified method selector stored outside the Mixin class, such as a
     * refmap value. Resource selectors have no handler metadata, so this only follows the safest
     * shape: one unique current method with the same name and return type whose parameters are the
     * old parameters plus at most three insertions.
     */
    public String translateResourceSelector(String selectorText) {
        return planResourceSelector(selectorText)
                .map(ResourceSelectorRepair::replacement)
                .orElse(selectorText);
    }

    /**
     * Repairs handlers whose source selector can only be related to the host through a refmap.
     * Annotation text remains unchanged because Mixin still uses it as the refmap lookup key.
     */
    public byte[] translateRefmapHandlers(
            byte[] classBytes, MixinRefmapRepairIndex repairIndex) {
        if (!isAvailable() || classBytes == null || repairIndex == null || repairIndex.isEmpty()) {
            return classBytes;
        }

        ClassNode classNode = new ClassNode();
        new ClassReader(classBytes).accept(classNode, 0);
        if (mixinRemapDisabled(classNode)) return classBytes;
        String mixinOwner = soleOwner(mixinOwners(classNode));
        if (mixinOwner == null) return classBytes;

        List<PendingRepair> pending = new ArrayList<>();
        for (MethodNode handler : classNode.methods) {
            List<AnnotationNode> injectors = new ArrayList<>();
            for (List<AnnotationNode> annotations : annotationLists(handler)) {
                for (AnnotationNode annotation : annotations) {
                    if (!isInjector(annotation.desc) || remapDisabled(annotation)) {
                        continue;
                    }
                    injectors.add(annotation);
                }
            }
            List<OuterSelectorSite> sites = outerSelectorSites(injectors);
            List<MixinHandlerResignature.ParamInsert> handlerInserts = null;
            String finalHandlerDescriptor = null;
            AnnotationNode matchingInjector = null;
            boolean conflicting = false;
            for (OuterSelectorSite site : sites) {
                MixinRefmapRepairIndex.Repair repair = repairIndex
                        .find(classNode.name, site.selector()).orElse(null);
                if (repair == null || !mixinOwner.equals(repair.targetOwner())) continue;
                List<MixinHandlerResignature.ParamInsert> inserts =
                        refmapHandlerInserts(handler, site.injector().desc, repair);
                if (inserts == null || inserts.isEmpty()) continue;
                String candidate = descriptorAfterInsertions(handler.desc, inserts);
                if (candidate == null
                        || (matchingInjector != null && matchingInjector != site.injector())
                        || (finalHandlerDescriptor != null
                                && (!finalHandlerDescriptor.equals(candidate)
                                    || !handlerInserts.equals(inserts)))) {
                    conflicting = true;
                    break;
                }
                matchingInjector = site.injector();
                finalHandlerDescriptor = candidate;
                handlerInserts = inserts;
            }
            if (conflicting) {
                LOGGER.debug("Declined refmap-linked Mixin repair for {}.{}{}: multiple layouts",
                        classNode.name, handler.name, handler.desc);
                continue;
            }
            if (finalHandlerDescriptor != null
                    && injectors.size() == 1
                    && outerSelectorsAcceptLayout(handler, sites, Set.of(mixinOwner),
                            finalHandlerDescriptor, classNode.name, repairIndex, true)) {
                pending.add(new HandlerOnlyRepair(handler, handlerInserts));
            } else if (finalHandlerDescriptor != null) {
                LOGGER.debug("Declined refmap-linked Mixin repair for {}.{}{}: not every "
                        + "outer selector accepts the same handler layout",
                        classNode.name, handler.name, handler.desc);
            }
        }
        pending.removeIf(repair -> !bodyMembersResolveOnHost(repair.handler()));
        if (pending.isEmpty()) return classBytes;

        try {
            for (PendingRepair repair : pending) {
                if (!repair.apply()) return classBytes;
            }
            ClassWriter writer = new com.retromod.util.SafeClassWriter(ClassWriter.COMPUTE_FRAMES);
            classNode.accept(writer);
            LOGGER.debug(RetromodLog.DETAIL, "Automatically repaired {} refmap-linked Mixin handler(s) in {}",
                    pending.size(), classNode.name);
            return writer.toByteArray();
        } catch (Throwable t) {
            LOGGER.debug("Could not verify refmap-linked Mixin repair in {} ({}). Keeping it unchanged.",
                    classNode.name, t.toString());
            return classBytes;
        }
    }

    /**
     * Applies every safe automatic repair in one Mixin class.
     *
     * <p>Selector-only changes form the fallback. Coupled handler changes are published only after
     * all insertions succeed and ASM can rebuild the class frames.
     */
    public byte[] translate(byte[] classBytes) {
        return translate(classBytes, MixinRefmapRepairIndex.empty());
    }

    /**
     * Applies automatic repairs with exact source-selector relationships from the same archive.
     * Direct and refmap-linked selectors that share a handler must prove one common layout before
     * either the handler or its direct selector text changes.
     */
    public byte[] translate(byte[] classBytes, MixinRefmapRepairIndex repairIndex) {
        return translate(classBytes, repairIndex, null);
    }

    /** As above, with the check of what a handler this pass wakes would load; null builds one from the host index alone. */
    byte[] translate(byte[] classBytes, MixinRefmapRepairIndex repairIndex, MixinLinkCheck links) {
        if (!isAvailable() || classBytes == null) return classBytes;
        if (repairIndex == null) repairIndex = MixinRefmapRepairIndex.empty();

        ClassNode classNode = new ClassNode();
        new ClassReader(classBytes).accept(classNode, 0);
        if (mixinRemapDisabled(classNode)) return classBytes;
        Set<String> mixinOwners = mixinOwners(classNode);
        if (mixinOwners.isEmpty()) return classBytes;

        boolean selectorChanged = false;
        int selectorRepairs = 0;
        List<PendingRepair> pending = new ArrayList<>();

        for (MethodNode method : classNode.methods) {
            MethodScan scan = scanMethod(
                    method, mixinOwners, classNode, repairIndex);
            selectorChanged |= scan.selectorChanged();
            selectorRepairs += scan.selectorRepairs();
            // One handler cannot safely accept two independently inferred layouts.
            if (scan.pending().size() == 1) {
                pending.add(scan.pending().get(0));
            } else if (scan.pending().size() > 1) {
                LOGGER.debug("Declined automatic Mixin repair for {}.{}{}: multiple handler layouts",
                        classNode.name, method.name, method.desc);
            }
        }

        pending.removeIf(repair -> !bodyMembersResolveOnHost(repair.handler()));
        declineUnlinkedWakeUps(pending, classNode, links);
        if (!selectorChanged && pending.isEmpty()) return classBytes;

        ClassWriter fallbackWriter = new ClassWriter(0);
        classNode.accept(fallbackWriter);
        byte[] selectorOnlyFallback = fallbackWriter.toByteArray();
        if (pending.isEmpty()) {
            LOGGER.debug(RetromodLog.DETAIL, "Automatically translated {} Mixin selector(s) in {}",
                    selectorRepairs, classNode.name);
            return selectorOnlyFallback;
        }

        try {
            int handlerRepairs = 0;
            for (PendingRepair repair : pending) {
                if (!repair.apply()) {
                    LOGGER.debug("Declined coupled Mixin handler repair in {}", classNode.name);
                    return selectorOnlyFallback;
                }
                handlerRepairs++;
            }
            ClassWriter writer = new com.retromod.util.SafeClassWriter(ClassWriter.COMPUTE_FRAMES);
            classNode.accept(writer);
            LOGGER.debug(RetromodLog.DETAIL, "Automatically translated {} Mixin selector(s) and {} handler(s) in {}",
                    selectorRepairs, handlerRepairs, classNode.name);
            return writer.toByteArray();
        } catch (Throwable t) {
            LOGGER.debug("Could not verify automatic Mixin repair in {} ({}). "
                    + "Keeping selector-only changes.", classNode.name, t.toString());
            return selectorOnlyFallback;
        }
    }

    private MethodScan scanMethod(MethodNode method, Set<String> mixinOwners,
            ClassNode mixin, MixinRefmapRepairIndex repairIndex) {
        String mixinClass = mixin.name;
        MutableScan scan = new MutableScan();
        List<AnnotationNode> injectors = new ArrayList<>();
        for (List<AnnotationNode> annotations : annotationLists(method)) {
            for (AnnotationNode annotation : annotations) {
                if (annotation == null || annotation.desc == null || remapDisabled(annotation)) {
                    continue;
                }
                if (isInjector(annotation.desc)) {
                    injectors.add(annotation);
                } else if (OVERWRITE.equals(annotation.desc)) {
                    PendingRepair repair = overwriteRepair(method, mixinOwners);
                    if (repair != null) scan.pending.add(repair);
                } else if (INVOKER.equals(annotation.desc)) {
                    if (repairInvoker(method, annotation, mixinOwners)) {
                        scan.selectorChanged = true;
                        scan.selectorRepairs++;
                    }
                }
            }
        }
        scanOuterSelectors(method, injectors, mixinOwners, mixinClass, repairIndex, scan);
        for (AnnotationNode injector : injectors) {
            scanAtSelectors(method, injector, mixinOwners, mixin, repairIndex, scan);
        }
        return new MethodScan(scan.selectorChanged, scan.selectorRepairs, List.copyOf(scan.pending));
    }

    private void scanOuterSelectors(MethodNode handler, List<AnnotationNode> injectors,
            Set<String> mixinOwners, String mixinClass,
            MixinRefmapRepairIndex repairIndex, MutableScan scan) {
        List<OuterSelectorSite> sites = outerSelectorSites(injectors);
        if (sites.isEmpty()) return;

        List<SelectorDecision> decisions = new ArrayList<>(sites.size());
        List<List<MixinHandlerResignature.ParamInsert>> indexedInserts =
                new ArrayList<>(sites.size());
        boolean retypesHandler = false;
        for (OuterSelectorSite site : sites) {
            SelectorDecision decision = outerSelectorDecision(
                    handler, site.injector(), mixinOwners, site.selector());
            MixinRefmapRepairIndex.Repair indexedRepair = repairIndex
                    .find(mixinClass, site.selector()).orElse(null);
            List<MixinHandlerResignature.ParamInsert> refmapInserts =
                    indexedRepair != null && mixinOwners.contains(indexedRepair.targetOwner())
                            ? refmapHandlerInserts(
                                    handler, site.injector().desc, indexedRepair)
                            : null;
            decisions.add(decision);
            indexedInserts.add(refmapInserts);
            retypesHandler |= decision != null && !decision.handlerInserts().isEmpty();
            retypesHandler |= refmapInserts != null && !refmapInserts.isEmpty();
        }

        if (!retypesHandler) {
            for (int i = 0; i < sites.size(); i++) {
                OuterSelectorSite site = sites.get(i);
                applyDecision(handler, site.values(), site.valueIndex(), decisions.get(i), scan);
            }
            return;
        }
        if (injectors.size() != 1) {
            LOGGER.debug("Declined automatic Mixin repair for {}{}: multiple injector annotations",
                    handler.name, handler.desc);
            return;
        }

        List<MixinHandlerResignature.ParamInsert> sharedInserts = null;
        String finalHandlerDescriptor = null;
        boolean requireCompleteEvidence = false;
        for (int i = 0; i < decisions.size(); i++) {
            SelectorDecision decision = decisions.get(i);
            requireCompleteEvidence |= decision != null
                    && decision.replacement() != null
                    && !decision.handlerInserts().isEmpty();
            requireCompleteEvidence |= indexedInserts.get(i) != null
                    && !indexedInserts.get(i).isEmpty();
            List<List<MixinHandlerResignature.ParamInsert>> candidates = List.of(
                    decision != null ? decision.handlerInserts() : List.of(),
                    indexedInserts.get(i) != null ? indexedInserts.get(i) : List.of());
            for (List<MixinHandlerResignature.ParamInsert> inserts : candidates) {
                if (inserts.isEmpty()) continue;
                String candidate = descriptorAfterInsertions(handler.desc, inserts);
                if (candidate == null) return;
                if (finalHandlerDescriptor == null) {
                    finalHandlerDescriptor = candidate;
                    sharedInserts = inserts;
                } else if (!finalHandlerDescriptor.equals(candidate)
                        || !sharedInserts.equals(inserts)) {
                    LOGGER.debug("Declined automatic Mixin repair for {}{}: outer selectors "
                            + "require different handler layouts", handler.name, handler.desc);
                    return;
                }
            }
        }
        if (finalHandlerDescriptor == null
                || !outerSelectorsAcceptLayout(handler, sites, mixinOwners,
                        finalHandlerDescriptor, mixinClass, repairIndex,
                        requireCompleteEvidence)) {
            return;
        }

        List<SelectorReplacement> replacements = new ArrayList<>();
        for (int i = 0; i < sites.size(); i++) {
            SelectorDecision decision = decisions.get(i);
            if (decision == null || decision.replacement() == null) continue;
            OuterSelectorSite site = sites.get(i);
            if (!decision.replacement().equals(site.values().get(site.valueIndex()))) {
                replacements.add(new SelectorReplacement(
                        site.values(), site.valueIndex(), decision.replacement()));
            }
        }
        scan.pending.add(new MultiSelectorCoupledRepair(handler, replacements, sharedInserts));
        scan.selectorRepairs += replacements.size();
    }

    private static List<OuterSelectorSite> outerSelectorSites(List<AnnotationNode> injectors) {
        List<OuterSelectorSite> sites = new ArrayList<>();
        for (AnnotationNode injector : injectors) {
            if (injector.values == null) continue;
            for (int i = 0; i + 1 < injector.values.size(); i += 2) {
                if (!"method".equals(injector.values.get(i))) continue;
                Object value = injector.values.get(i + 1);
                if (value instanceof String selector) {
                    sites.add(new OuterSelectorSite(
                            injector, injector.values, i + 1, selector));
                } else if (value instanceof List<?> selectors) {
                    @SuppressWarnings("unchecked")
                    List<Object> mutable = (List<Object>) selectors;
                    for (int j = 0; j < mutable.size(); j++) {
                        if (mutable.get(j) instanceof String selector) {
                            sites.add(new OuterSelectorSite(injector, mutable, j, selector));
                        }
                    }
                }
            }
        }
        return sites;
    }

    private void scanAtSelectors(MethodNode handler, AnnotationNode injector, Set<String> mixinOwners, ClassNode mixin,
            MixinRefmapRepairIndex repairIndex, MutableScan scan) {
        String mixinClass = mixin.name;
        for (AnnotationNode at : collectAtAnnotations(injector)) {
            if (at.values == null || remapDisabled(at)) continue;
            for (int i = 0; i + 1 < at.values.size(); i += 2) {
                if (!"target".equals(at.values.get(i))
                        || !(at.values.get(i + 1) instanceof String selector)) {
                    continue;
                }
                // A @ModifyArg or @ModifyArgs names arguments of the call by index, which new leading parameters move.
                if (MixinArgumentIndexRepair.handles(injector.desc)) {
                    PendingRepair repair = argumentIndexRepair(handler, injector, mixinOwners, selector, at.values, i + 1,
                            mixinClass, repairIndex);
                    // A source-named selector is related to the host only through its refmap, which already names the new call.
                    if (repair == null) repair = refmapArgumentIndexRepair(handler, injector, selector, mixinClass, repairIndex);
                    if (repair != null) scan.pending.add(repair);
                    continue;
                }
                SelectorDecision decision = atSelectorDecision(handler, injector, selector, mixin, mixinOwners);
                // A source-named selector is related to the host only through its refmap, which already names the grown call.
                if (decision == null) decision = refmapCallDecision(handler, injector, selector, mixin, mixinOwners, repairIndex);
                applyDecision(handler, at.values, i + 1, decision, scan);
            }
        }
    }

    /** The call target's proven parameter addition with the argument indices it moves, or null. */
    private PendingRepair argumentIndexRepair(MethodNode handler, AnnotationNode injector, Set<String> mixinOwners,
            String selectorText, List<Object> values, int valueIndex, String mixinClass, MixinRefmapRepairIndex repairIndex) {
        ParsedSelector selector = ParsedSelector.parse(selectorText, true);
        if (selector == null || selector.owner() == null) return null;
        MethodChange added = resolveAddedParameters(selector.owner(), selector.name(), selector.descriptor(),
                targetMethods.getMethodsInHierarchy(selector.owner()));
        if (added == null) {
            added = resolveLostParameters(selector.owner(), selector.name(), selector.descriptor());
            // A shorter call is only proven where the methods the mixin injects into make it on this host.
            if (added != null && !injectedMethodsCall(injector, mixinOwners, selector.owner(), added)) return null;
        }
        if (added == null) return null;
        MixinArgumentIndexRepair.Plan plan = withOuterLocals(handler, injector, MixinArgumentIndexRepair.plan(
                handler, injector, selector.descriptor(), added.descriptor()), mixinClass, repairIndex);
        return plan == null ? null : new ArgumentIndexPending(handler, plan, values, valueIndex,
                selector.withMethod(added.name(), added.descriptor()));
    }

    /**
     * Adds the moves of {@code @Local(argsOnly = true)} sugar when the method the handler injects into gained
     * parameters too, proven by its refmap or the host. Null when such a local cannot be moved safely.
     */
    private MixinArgumentIndexRepair.Plan withOuterLocals(MethodNode handler, AnnotationNode injector,
            MixinArgumentIndexRepair.Plan plan, String mixinClass, MixinRefmapRepairIndex repairIndex) {
        if (plan == null) return null;
        String[] change = null;
        for (OuterSelectorSite site : outerSelectorSites(List.of(injector))) {
            String[] found = null;
            MixinRefmapRepairIndex.Repair repair = repairIndex.find(mixinClass, site.selector()).orElse(null);
            ParsedSelector selector = ParsedSelector.parse(site.selector());
            if (repair != null) {
                found = new String[]{repair.oldTargetDescriptor(), repair.newTargetDescriptor(), String.valueOf(repair.targetAccess())};
            } else if (selector != null && selector.owner() != null) {
                MethodChange added = resolveAddedParameters(selector.owner(), selector.name(), selector.descriptor(),
                        targetMethods.getDeclaredMethods(selector.owner()));
                if (added != null) found = new String[]{selector.descriptor(), added.descriptor(), String.valueOf(added.access())};
            }
            if (found == null) continue;
            if (change != null && !Arrays.equals(change, found)) return null;
            change = found;
        }
        if (change == null) return plan;
        boolean isStatic = (Integer.parseInt(change[2]) & Opcodes.ACC_STATIC) != 0;
        Map<AnnotationNode, Integer> moved = MixinArgumentIndexRepair.movedLocals(handler, change[0], change[1], isStatic);
        return moved == null ? null : plan.withLocals(moved);
    }

    /** The argument-index repair for a selector whose refmap value was repaired; the selector text stays the refmap key. */
    private PendingRepair refmapArgumentIndexRepair(MethodNode handler, AnnotationNode injector, String selector,
            String mixinClass, MixinRefmapRepairIndex repairIndex) {
        MixinRefmapRepairIndex.Repair repair = repairIndex.find(mixinClass, selector).orElse(null);
        if (repair == null) return null;
        MixinArgumentIndexRepair.Plan plan = withOuterLocals(handler, injector, MixinArgumentIndexRepair.plan(
                handler, injector, repair.oldTargetDescriptor(), repair.newTargetDescriptor()), mixinClass, repairIndex);
        return plan == null ? null : new ArgumentIndexPending(handler, plan, null, -1, null);
    }

    private SelectorDecision outerSelectorDecision(MethodNode handler, AnnotationNode injector,
            Set<String> mixinOwners, String selectorText) {
        ParsedSelector selector = ParsedSelector.parse(selectorText);
        String owner = selector != null && selector.owner() != null
                ? selector.owner() : soleOwner(mixinOwners);
        if (owner == null) return null;

        if (selector == null) {
            if (INJECT.equals(injector.desc) && isBareMethodName(selectorText)) {
                String exact = exactOverloadForBareInject(owner, selectorText, handler);
                if (exact != null) return new SelectorDecision(exact, List.of());
                List<MixinHandlerResignature.ParamInsert> inserts =
                        inferBareInjectInserts(owner, selectorText, handler);
                if (inserts != null && !inserts.isEmpty()) {
                    return new SelectorDecision(null, inserts);
                }
            }
            return null;
        }

        // Some older Mixin versions accepted a nonempty prefix of the target arguments. Current
        // Mixin requires every target argument once a handler captures any of them. The selector
        // itself is already exact here, so the indexed host method proves both the missing suffix
        // and its order. A callback-only handler remains the supported zero-capture form.
        if (INJECT.equals(injector.desc)
                && targetMethods.hasMethod(owner, selector.name(), selector.descriptor())) {
            List<MixinHandlerResignature.ParamInsert> inserts =
                    exactTargetTrailingInserts(handler, selector.descriptor());
            if (inserts != null && !inserts.isEmpty()) {
                return new SelectorDecision(null, inserts);
            }
        }

        MethodChange added = resolveAddedParameters(owner, selector.name(), selector.descriptor(),
                targetMethods.getDeclaredMethods(owner));
        if (added != null) {
            String replacement = selector.withMethod(added.name(), added.descriptor());
            if (INJECT.equals(injector.desc)) {
                List<MixinHandlerResignature.ParamInsert> handlerInserts =
                        injectHandlerInserts(handler, selector.descriptor(), added);
                if (handlerInserts == null) return null;
                return new SelectorDecision(replacement, handlerInserts);
            }
            if (MODIFY_RETURN.equals(injector.desc) || MODIFY_EXPRESSION.equals(injector.desc)) {
                List<MixinHandlerResignature.ParamInsert> handlerInserts =
                        valueModifierHandlerInserts(handler, injector.desc,
                                selector.descriptor(), added.descriptor(), added.access(),
                                added.inserts());
                if (handlerInserts == null) return null;
                return new SelectorDecision(replacement, handlerInserts);
            }
            return null;
        }

        // A zero-capture callback does not depend on the target parameters. Restrict arbitrary
        // descriptor drift to injection points whose position does not depend on a call target,
        // local layout, slice, or ordinal.
        if (INJECT.equals(injector.desc)
                && zeroCaptureInjectIsIndependent(handler, injector, selector.descriptor())) {
            MethodChange replacement = resolveUniqueSameNameDescriptor(
                    owner, selector.name(), selector.descriptor());
            if (replacement != null) {
                return new SelectorDecision(
                        selector.withMethod(replacement.name(), replacement.descriptor()), List.of());
            }
        }
        return null;
    }

    private SelectorDecision atSelectorDecision(MethodNode handler, AnnotationNode injector,
            String selectorText, ClassNode mixin, Set<String> mixinOwners) {
        String injectorDesc = injector.desc;
        String mixinClass = mixin.name;
        ParsedSelector selector = ParsedSelector.parse(selectorText);
        if (selector == null || selector.owner() == null) return null;

        MethodChange added = resolveAddedParameters(
                selector.owner(), selector.name(), selector.descriptor(),
                targetMethods.getMethodsInHierarchy(selector.owner()));
        // A call that gained a parameter of a type it already took is followed only where a curated entry says which is new.
        boolean curated = false;
        if (added == null && MixinForwardedArguments.mirrorsCall(injectorDesc)) {
            added = curatedGrowth(selector);
            curated = added != null;
        }
        // An @Inject at such a call found nothing before, so it moves only when each local it reads is proven on the host.
        if (added == null && INJECT.equals(injectorDesc)) return curatedInjectDecision(handler, injector, selector, mixinOwners);
        if (added == null) return null;
        String replacement = selector.withMethod(added.name(), added.descriptor());

        if (SELECTOR_ONLY_AT_INJECTORS.contains(injectorDesc)) {
            return new SelectorDecision(replacement, List.of());
        }
        if (!MixinForwardedArguments.mirrorsCall(injectorDesc)) return null;

        List<MixinHandlerResignature.ParamInsert> shifted =
                callMirroringHandlerInserts(handler, injectorDesc, selector, added.inserts());
        if (shifted == null) return null;
        // The handler's own calls must pass the new arguments on; a body that hides them keeps the old point, which finds nothing.
        int receiverOffset = callMirroringReceiverOffset(handler, selector);
        MixinForwardedArguments.Sugar sugar = callMirroringSugar(handler, injectorDesc, selector);
        if (!sugarCapturesResolve(sugar, injector, mixinOwners, selector.owner(), added.name(), added.descriptor())) return null;
        MixinForwardedArguments.Plan forwarding = MixinForwardedArguments.plan(mixin, handler, injectorDesc, selector.owner(),
                selector.name(), selector.descriptor(), added.descriptor(), receiverOffset, shifted);
        if (forwarding == null) {
            LOGGER.debug("Declined automatic Mixin repair for {}.{}{}: its code cannot be shown to hand on the new "
                    + "arguments of {} (such as an Operation that leaves the handler, or an argument array not built "
                    + "in place), so its point stays on the old call", mixinClass, handler.name, handler.desc, replacement);
            return null;
        }
        // The inference declined such a call before, as the retype declined sugar, so the handler found nothing and its
        // class must link before it runs.
        return new SelectorDecision(replacement, shifted, curated || sugar.present() ? forwarding.waking() : forwarding);
    }

    /** Moves an @Inject to a curated grown call when every local it captures is the same local in each host method. */
    private SelectorDecision curatedInjectDecision(MethodNode handler, AnnotationNode injector, ParsedSelector selector,
            Set<String> mixinOwners) {
        MethodChange growth = curatedGrowth(selector);
        if (growth == null) return null;
        MethodInsnNode call = new MethodInsnNode(Opcodes.INVOKEVIRTUAL, selector.owner(), growth.name(), growth.descriptor());
        List<MethodNode> injected = injectedHostMethods(injector, mixinOwners, call.owner, call.name, call.desc);
        if (injected == null || !MixinInjectLocalCaptures.provenAt(handler, injector, injected, call)) {
            LOGGER.debug("Declined automatic Mixin repair for {}{}: the locals it captures are not proven in the host methods "
                    + "that make {}.{}{}, so its point stays on the old call", handler.name, handler.desc, call.owner, call.name,
                    call.desc);
            return null;
        }
        return SelectorDecision.waking(selector.withMethod(growth.name(), growth.descriptor()));
    }

    /** The curated growth of a call whose new parameters repeat a type it already took, when the host has its new shape. */
    private MethodChange curatedGrowth(ParsedSelector selector) {
        MixinCuratedInsertions.Growth growth =
                MixinCuratedInsertions.find(selector.owner(), selector.name(), selector.descriptor());
        if (growth == null || targetMethods.hasMethod(selector.owner(), selector.name(), selector.descriptor())) return null;
        for (FuzzyMethodResolver.MethodInfo method : targetMethods.getMethodsInHierarchy(selector.owner())) {
            if (method.name().equals(growth.name()) && method.descriptor().equals(growth.newDesc())) {
                return new MethodChange(method.name(), method.descriptor(), method.access(), growth.inserts());
            }
        }
        return null;
    }

    /** Retypes a call-mirroring handler whose Yarn-named point resolves through a refmap value moved to a grown call. */
    private SelectorDecision refmapCallDecision(MethodNode handler, AnnotationNode injector, String selectorText, ClassNode mixin,
            Set<String> mixinOwners, MixinRefmapRepairIndex repairIndex) {
        String injectorDesc = injector.desc;
        if (!MixinForwardedArguments.mirrorsCall(injectorDesc)) return null;
        // The refmap repair already moved the value; the annotation text stays as it is, since it is the refmap key.
        MixinRefmapRepairIndex.Repair repair = repairIndex.find(mixin.name, selectorText).orElse(null);
        if (repair == null || repair.targetName() == null || repair.insertions().isEmpty()) return null;
        ParsedSelector call = new ParsedSelector(selectorText, repair.targetOwner(), repair.targetName(),
                repair.oldTargetDescriptor());
        List<MixinHandlerResignature.ParamInsert> shifted = callMirroringHandlerInserts(handler, injectorDesc, call,
                repair.insertions());
        if (shifted == null) return null;
        MixinForwardedArguments.Sugar sugar = callMirroringSugar(handler, injectorDesc, call);
        if (!sugarCapturesResolve(sugar, injector, mixinOwners, repair.targetOwner(), repair.targetName(),
                repair.newTargetDescriptor())) {
            return null;
        }
        // The handler takes the receiver exactly when the grown call is an instance call; a change of kind is not a growth.
        int receiverOffset = callMirroringReceiverOffset(handler, call);
        boolean isStatic = (repair.targetAccess() & Opcodes.ACC_STATIC) != 0;
        if (receiverOffset != (isStatic ? 0 : 1)) return null;
        MixinForwardedArguments.Plan forwarding = MixinForwardedArguments.plan(mixin, handler, injectorDesc,
                repair.targetOwner(), repair.targetName(), repair.oldTargetDescriptor(), repair.newTargetDescriptor(),
                receiverOffset, shifted);
        if (forwarding == null) {
            LOGGER.debug("Declined refmap-linked Mixin repair for {}.{}{}: its code cannot be shown to hand on the new "
                    + "arguments of {}.{}{}", mixin.name, handler.name, handler.desc, repair.targetOwner(), repair.targetName(),
                    repair.newTargetDescriptor());
            return null;
        }
        // Mixin refused the old layout on the grown call, so the handler never ran and its class must link before it does.
        return new SelectorDecision(null, shifted, forwarding.waking());
    }

    private PendingRepair overwriteRepair(MethodNode method, Set<String> mixinOwners) {
        String owner = soleOwner(mixinOwners);
        if (owner == null || method.name.startsWith("<")) return null;
        MethodChange change = resolveAddedParameters(owner, method.name, method.desc,
                targetMethods.getDeclaredMethods(owner));
        if (change == null || staticness(method.access) != staticness(change.access())) return null;
        if (MixinHandlerResignature.hasUnsafeParamAnnotations(method)) return null;
        return new HandlerOnlyRepair(method, change.inserts());
    }

    /**
     * Repairs an explicit or convention-named invoker when one declared target keeps the exact
     * descriptor and a meaningful name token. This covers moves such as findSlot to getHoveredSlot
     * without treating every unique ()V method as a rename.
     */
    private boolean repairInvoker(MethodNode method, AnnotationNode invoker, Set<String> mixinOwners) {
        String owner = soleOwner(mixinOwners);
        if (owner == null) return false;
        String oldName = annotationString(invoker, "value");
        if (oldName == null || oldName.isBlank()) oldName = inferredInvokerName(method.name);
        if (oldName == null || oldName.startsWith("<")
                || targetMethods.hasMethod(owner, oldName, method.desc)) {
            return false;
        }

        List<FuzzyMethodResolver.MethodInfo> matches = new ArrayList<>();
        for (FuzzyMethodResolver.MethodInfo candidate : targetMethods.getDeclaredMethods(owner)) {
            if (!candidate.descriptor().equals(method.desc)) continue;
            if (staticness(candidate.access()) != staticness(method.access)) continue;
            if (!sharesSemanticToken(oldName, candidate.name())) continue;
            matches.add(candidate);
        }
        if (matches.size() != 1) return false;
        putAnnotationString(invoker, "value", matches.get(0).name());
        return true;
    }

    private MethodChange resolveAddedParameters(String owner, String name, String oldDesc,
            List<FuzzyMethodResolver.MethodInfo> candidates) {
        if (targetMethods.hasMethod(owner, name, oldDesc)) return null;
        List<MethodChange> matches = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (FuzzyMethodResolver.MethodInfo candidate : candidates) {
            if (!candidate.name().equals(name)) continue;
            String key = candidate.name() + candidate.descriptor();
            if (!seen.add(key)) continue;
            List<MixinHandlerResignature.ParamInsert> inserts =
                    inferPureInsertions(oldDesc, candidate.descriptor());
            if (inserts == null || inserts.isEmpty()
                    || inserts.size() > MAX_INSERTED_PARAMETERS) {
                continue;
            }
            matches.add(new MethodChange(candidate.name(), candidate.descriptor(),
                    candidate.access(), inserts));
        }
        return matches.size() == 1 ? matches.get(0) : null;
    }

    /** The one method of this name the owner declares that keeps some of the old parameters in order and lost the rest. */
    private MethodChange resolveLostParameters(String owner, String name, String oldDesc) {
        if (targetMethods.hasMethod(owner, name, oldDesc)) return null;
        Map<String, MethodChange> matches = new LinkedHashMap<>();
        // Constructors are indexed apart from methods.
        List<FuzzyMethodResolver.MethodInfo> declared = "<init>".equals(name)
                ? targetMethods.getConstructors(owner) : targetMethods.getDeclaredMethods(owner);
        int oldCount = Type.getArgumentTypes(oldDesc).length;
        for (FuzzyMethodResolver.MethodInfo candidate : declared) {
            if (!candidate.name().equals(name)) continue;
            // A member as long as the old call, or longer, may be its real successor with a changed or added type.
            if (Type.getArgumentTypes(candidate.descriptor()).length >= oldCount) return null;
            int[] kept = MixinArgumentIndexRepair.keptPositions(oldDesc, candidate.descriptor());
            if (kept == null || lostCount(kept) > MAX_INSERTED_PARAMETERS) continue;
            matches.putIfAbsent(candidate.descriptor(),
                    new MethodChange(candidate.name(), candidate.descriptor(), candidate.access(), List.of()));
        }
        return matches.size() == 1 ? matches.values().iterator().next() : null;
    }

    /** Whether each method the injector names exists on the host's target class and calls {@code change} on {@code owner}. */
    private boolean injectedMethodsCall(AnnotationNode injector, Set<String> mixinOwners, String owner, MethodChange change) {
        List<OuterSelectorSite> sites = outerSelectorSites(List.of(injector));
        if (sites.isEmpty()) return false;
        for (OuterSelectorSite site : sites) {
            String selector = site.selector();
            if (selector.indexOf('*') >= 0) return false;
            List<String> classes = new ArrayList<>(mixinOwners);
            if (selector.startsWith("L") && selector.indexOf(';') > 1) {
                classes = List.of(selector.substring(1, selector.indexOf(';')));
                selector = selector.substring(selector.indexOf(';') + 1);
            }
            int paren = selector.indexOf('(');
            String name = paren < 0 ? selector : selector.substring(0, paren);
            String desc = paren < 0 ? null : selector.substring(paren);
            if (classes.isEmpty()) return false;
            for (String target : classes) {
                if (!anyMethodCalls(hostCode.apply(target), name, desc, owner, change)) return false;
            }
        }
        return true;
    }

    private static boolean anyMethodCalls(ClassNode target, String name, String desc, String owner, MethodChange change) {
        if (target == null) return false;
        for (MethodNode method : target.methods) {
            if (!method.name.equals(name) || (desc != null && !method.desc.equals(desc)) || method.instructions == null) continue;
            for (var insn : method.instructions) {
                if (insn instanceof MethodInsnNode call && call.owner.equals(owner) && call.name.equals(change.name())
                        && call.desc.equals(change.descriptor())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static int lostCount(int[] positions) {
        int lost = 0;
        for (int position : positions) if (position < 0) lost++;
        return lost;
    }

    private MethodChange resolveUniqueSameNameDescriptor(String owner, String name, String oldDesc) {
        if (targetMethods.hasMethod(owner, name, oldDesc)) return null;
        String oldReturn = returnDescriptor(oldDesc);
        if (oldReturn == null) return null;
        Map<String, FuzzyMethodResolver.MethodInfo> unique = new LinkedHashMap<>();
        for (FuzzyMethodResolver.MethodInfo candidate : targetMethods.getDeclaredMethods(owner)) {
            if (!candidate.name().equals(name)
                    || !oldReturn.equals(returnDescriptor(candidate.descriptor()))) {
                continue;
            }
            unique.putIfAbsent(candidate.name() + candidate.descriptor(), candidate);
        }
        if (unique.size() != 1) return null;
        FuzzyMethodResolver.MethodInfo candidate = unique.values().iterator().next();
        return new MethodChange(candidate.name(), candidate.descriptor(),
                candidate.access(), List.of());
    }

    private List<MixinHandlerResignature.ParamInsert> injectHandlerInserts(
            MethodNode handler, String oldTargetDesc, MethodChange change) {
        Type[] handlerArgs = safeArgumentTypes(handler.desc);
        Type[] oldArgs = safeArgumentTypes(oldTargetDesc);
        if (handlerArgs == null || oldArgs == null) return null;
        int callback = MixinHandlerResignature.callbackIndex(handlerArgs);
        if (callback < 0 || callback != handlerArgs.length - 1) return null;
        if (!callbackMatchesReturn(handlerArgs[callback], returnDescriptor(change.descriptor()))) {
            return null;
        }
        if (callback == 0) return List.of();
        if (callback != oldArgs.length) return null;
        for (int i = 0; i < callback; i++) {
            if (!handlerArgs[i].equals(oldArgs[i])) return null;
        }
        if (MixinHandlerResignature.hasUnsafeParamAnnotations(handler)) return null;
        return change.inserts();
    }

    private static List<MixinHandlerResignature.ParamInsert> refmapHandlerInserts(
            MethodNode handler, String injectorDesc, MixinRefmapRepairIndex.Repair repair) {
        if (MODIFY_RETURN.equals(injectorDesc) || MODIFY_EXPRESSION.equals(injectorDesc)) {
            return valueModifierHandlerInserts(handler, injectorDesc,
                    repair.oldTargetDescriptor(), repair.newTargetDescriptor(),
                    repair.targetAccess(), repair.insertions());
        }
        if (!INJECT.equals(injectorDesc)) return null;

        Type[] handlerArgs = safeArgumentTypes(handler.desc);
        Type[] oldArgs = safeArgumentTypes(repair.oldTargetDescriptor());
        if (handlerArgs == null || oldArgs == null || oldArgs.length == 0
                || Type.getReturnType(handler.desc).getSort() != Type.VOID) {
            return null;
        }
        int callback = MixinHandlerResignature.callbackIndex(handlerArgs);
        if (callback != oldArgs.length || callback != handlerArgs.length - 1) return null;
        if (!callbackMatchesReturn(
                handlerArgs[callback], returnDescriptor(repair.newTargetDescriptor()))) {
            return null;
        }
        for (int i = 0; i < oldArgs.length; i++) {
            if (!handlerArgs[i].equals(oldArgs[i])) return null;
        }
        if (staticness(handler.access) != staticness(repair.targetAccess())
                || MixinHandlerResignature.hasUnsafeParamAnnotations(handler)) {
            return null;
        }
        return repair.insertions();
    }

    /**
     * Retypes a MixinExtras value modifier only when it captures either no target arguments or the
     * complete old target argument list. The intercepted value remains parameter zero, so target
     * insertions are shifted by one in the handler descriptor.
     */
    private static List<MixinHandlerResignature.ParamInsert> valueModifierHandlerInserts(
            MethodNode handler, String injectorDesc, String oldTargetDesc, String newTargetDesc,
            int targetAccess, List<MixinHandlerResignature.ParamInsert> targetInserts) {
        Type[] handlerArgs = safeArgumentTypes(handler.desc);
        Type[] oldTargetArgs = safeArgumentTypes(oldTargetDesc);
        String handlerReturn = returnDescriptor(handler.desc);
        String oldTargetReturn = returnDescriptor(oldTargetDesc);
        String newTargetReturn = returnDescriptor(newTargetDesc);
        if (handlerArgs == null || oldTargetArgs == null || handlerArgs.length == 0
                || handlerReturn == null || oldTargetReturn == null || newTargetReturn == null
                || !oldTargetReturn.equals(newTargetReturn)
                || !handlerArgs[0].getDescriptor().equals(handlerReturn)
                || !valueModifierStaticnessIsCompatible(handler.access, targetAccess)
                || MixinHandlerResignature.hasUnsafeParamAnnotations(handler)) {
            return null;
        }
        if (MODIFY_RETURN.equals(injectorDesc) && !handlerReturn.equals(newTargetReturn)) {
            return null;
        }
        if (handlerArgs.length == 1) return List.of();
        if (handlerArgs.length != oldTargetArgs.length + 1) return null;
        for (int i = 0; i < oldTargetArgs.length; i++) {
            if (!handlerArgs[i + 1].equals(oldTargetArgs[i])) return null;
        }

        List<MixinHandlerResignature.ParamInsert> shifted = new ArrayList<>();
        for (MixinHandlerResignature.ParamInsert insert : targetInserts) {
            if (insert.paramIndex() < 0 || insert.paramIndex() > oldTargetArgs.length) return null;
            shifted.add(new MixinHandlerResignature.ParamInsert(
                    insert.paramIndex() + 1, insert.typeDescriptor()));
        }
        return shifted;
    }

    private boolean outerSelectorsAcceptLayout(MethodNode handler, List<OuterSelectorSite> sites,
            Set<String> mixinOwners, String finalHandlerDescriptor, String mixinClass,
            MixinRefmapRepairIndex repairIndex, boolean requireEvidence) {
        for (OuterSelectorSite site : sites) {
            MixinRefmapRepairIndex.Repair indexedRepair = repairIndex == null || mixinClass == null
                    ? null : repairIndex.find(mixinClass, site.selector()).orElse(null);
            if (indexedRepair != null) {
                if (!mixinOwners.contains(indexedRepair.targetOwner())
                        || !handlerLayoutIsCompatible(handler.access, finalHandlerDescriptor,
                                site.injector().desc, indexedRepair.newTargetDescriptor(),
                                indexedRepair.targetAccess())) {
                    return false;
                }
                continue;
            }

            List<LiveOuterTarget> liveTargets = liveOuterTargets(site.selector(), mixinOwners);
            if (requireEvidence && liveTargets.isEmpty()) return false;
            for (LiveOuterTarget target : liveTargets) {
                if (!handlerLayoutIsCompatible(handler.access, finalHandlerDescriptor,
                        site.injector().desc, target.descriptor(), target.access())) {
                    return false;
                }
            }
        }
        return true;
    }

    private List<LiveOuterTarget> liveOuterTargets(
            String selectorText, Set<String> mixinOwners) {
        ParsedSelector selector = ParsedSelector.parse(selectorText);
        if (selector == null) {
            String owner = soleOwner(mixinOwners);
            if (owner == null || !isBareMethodName(selectorText)) return List.of();
            LinkedHashSet<LiveOuterTarget> targets = new LinkedHashSet<>();
            for (FuzzyMethodResolver.MethodInfo candidate : targetMethods.getDeclaredMethods(owner)) {
                if (selectorText.equals(candidate.name())) {
                    targets.add(new LiveOuterTarget(candidate.descriptor(), candidate.access()));
                }
            }
            return List.copyOf(targets);
        }

        String owner = selector.owner() != null ? selector.owner() : soleOwner(mixinOwners);
        if (owner == null) return List.of();
        LinkedHashSet<LiveOuterTarget> exact = new LinkedHashSet<>();
        for (FuzzyMethodResolver.MethodInfo candidate : targetMethods.getMethodsInHierarchy(owner)) {
            if (selector.name().equals(candidate.name())
                    && selector.descriptor().equals(candidate.descriptor())) {
                exact.add(new LiveOuterTarget(candidate.descriptor(), candidate.access()));
            }
        }
        if (!exact.isEmpty()) return List.copyOf(exact);

        MethodChange added = resolveAddedParameters(owner, selector.name(), selector.descriptor(),
                targetMethods.getDeclaredMethods(owner));
        return added == null
                ? List.of() : List.of(new LiveOuterTarget(added.descriptor(), added.access()));
    }

    private static boolean handlerLayoutIsCompatible(int handlerAccess, String handlerDesc,
            String injectorDesc, String targetDesc, int targetAccess) {
        Type[] handlerArgs = safeArgumentTypes(handlerDesc);
        Type[] targetArgs = safeArgumentTypes(targetDesc);
        String handlerReturn = returnDescriptor(handlerDesc);
        String targetReturn = returnDescriptor(targetDesc);
        if (handlerArgs == null || targetArgs == null
                || handlerReturn == null || targetReturn == null || targetAccess < 0) {
            return false;
        }

        if (MODIFY_RETURN.equals(injectorDesc) || MODIFY_EXPRESSION.equals(injectorDesc)) {
            if (handlerArgs.length == 0
                    || !handlerArgs[0].getDescriptor().equals(handlerReturn)
                    || !valueModifierStaticnessIsCompatible(handlerAccess, targetAccess)) {
                return false;
            }
            if (MODIFY_RETURN.equals(injectorDesc) && !handlerReturn.equals(targetReturn)) {
                return false;
            }
            int captured = handlerArgs.length - 1;
            if (captured > targetArgs.length) return false;
            for (int i = 0; i < captured; i++) {
                if (!handlerArgs[i + 1].equals(targetArgs[i])) return false;
            }
            return true;
        }

        if (!INJECT.equals(injectorDesc)
                || staticness(handlerAccess) != staticness(targetAccess)
                || !"V".equals(handlerReturn)) {
            return false;
        }
        int callback = MixinHandlerResignature.callbackIndex(handlerArgs);
        if (callback < 0 || callback != handlerArgs.length - 1
                || !callbackMatchesReturn(handlerArgs[callback], targetReturn)) {
            return false;
        }
        if (callback == 0) return true;
        if (callback != targetArgs.length) return false;
        for (int i = 0; i < callback; i++) {
            if (!handlerArgs[i].equals(targetArgs[i])) return false;
        }
        return true;
    }

    private static String descriptorAfterInsertions(String descriptor,
            List<MixinHandlerResignature.ParamInsert> inserts) {
        Type[] args = safeArgumentTypes(descriptor);
        String returnDesc = returnDescriptor(descriptor);
        if (args == null || returnDesc == null || inserts == null || inserts.isEmpty()) return null;
        List<Type> updated = new ArrayList<>(Arrays.asList(args));
        List<MixinHandlerResignature.ParamInsert> sorted = new ArrayList<>(inserts);
        sorted.sort(java.util.Comparator.comparingInt(
                MixinHandlerResignature.ParamInsert::paramIndex));
        try {
            for (int i = sorted.size() - 1; i >= 0; i--) {
                MixinHandlerResignature.ParamInsert insert = sorted.get(i);
                if (insert.paramIndex() < 0 || insert.paramIndex() > updated.size()) return null;
                Type type = Type.getType(insert.typeDescriptor());
                if (type.getSort() == Type.VOID || type.getSort() == Type.METHOD) return null;
                updated.add(insert.paramIndex(), type);
            }
            return Type.getMethodDescriptor(
                    Type.getType(returnDesc), updated.toArray(new Type[0]));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static boolean valueModifierStaticnessIsCompatible(
            int handlerAccess, int targetAccess) {
        if (targetAccess < 0) return false;
        boolean handlerStatic = (handlerAccess & Opcodes.ACC_STATIC) != 0;
        boolean targetStatic = (targetAccess & Opcodes.ACC_STATIC) != 0;
        return handlerStatic || !targetStatic;
    }

    /**
     * Completes a handler that captures a nonempty prefix of an exact target's parameters.
     * Missing middle parameters are not inferred here because skipping one can change the meaning
     * of every later local. Only a trailing suffix has the same behavior as the old handler body.
     */
    private List<MixinHandlerResignature.ParamInsert> exactTargetTrailingInserts(
            MethodNode handler, String targetDesc) {
        Type[] handlerArgs = safeArgumentTypes(handler.desc);
        Type[] targetArgs = safeArgumentTypes(targetDesc);
        if (handlerArgs == null || targetArgs == null) return null;
        int callback = MixinHandlerResignature.callbackIndex(handlerArgs);
        if (callback <= 0 || callback != handlerArgs.length - 1
                || callback >= targetArgs.length) {
            return null;
        }
        if (!callbackMatchesReturn(handlerArgs[callback], returnDescriptor(targetDesc))
                || MixinHandlerResignature.hasUnsafeParamAnnotations(handler)) {
            return null;
        }
        for (int i = 0; i < callback; i++) {
            if (!handlerArgs[i].equals(targetArgs[i])) return null;
        }

        int missing = targetArgs.length - callback;
        if (missing > MAX_INSERTED_PARAMETERS) return null;
        List<MixinHandlerResignature.ParamInsert> inserts = new ArrayList<>(missing);
        for (int i = callback; i < targetArgs.length; i++) {
            inserts.add(new MixinHandlerResignature.ParamInsert(
                    callback, targetArgs[i].getDescriptor()));
        }
        return inserts;
    }

    /**
     * Pins a bare {@code @Inject} name to the one host overload its handler was written for.
     *
     * <p>A Fabric mod without a refmap names its target by intermediary id alone, which is unique
     * per overload. After the remap that id becomes a Mojang name that several overloads can share,
     * and Mixin resolves a bare name to the first declaration. Minepathy's {@code method_18006} is
     * the four-argument {@code ItemEntity.merge}; as plain {@code merge} it bound to
     * {@code merge(ItemStack, ItemStack, int)} and failed with an invalid handler descriptor.
     *
     * <p>The handler's captured arguments and callback type are the target's exact parameters and
     * return kind, so the descriptor is appended only when the name is overloaded on the host and
     * exactly one overload matches them, with the same staticness.
     */
    private String exactOverloadForBareInject(String owner, String name, MethodNode handler) {
        Type[] handlerArgs = safeArgumentTypes(handler.desc);
        if (handlerArgs == null) return null;
        int callback = MixinHandlerResignature.callbackIndex(handlerArgs);
        if (callback <= 0) return null; // a zero-capture handler fits any overload
        List<Type> captured = Arrays.asList(Arrays.copyOf(handlerArgs, callback));

        Set<String> overloads = new HashSet<>();
        String match = null;
        int matches = 0;
        for (FuzzyMethodResolver.MethodInfo candidate : targetMethods.getDeclaredMethods(owner)) {
            if (!candidate.name().equals(name) || !overloads.add(candidate.descriptor())) continue;
            Type[] targetArgs = safeArgumentTypes(candidate.descriptor());
            if (targetArgs == null || !captured.equals(Arrays.asList(targetArgs))) continue;
            if (!callbackMatchesReturn(handlerArgs[callback],
                    returnDescriptor(candidate.descriptor()))) {
                continue;
            }
            if (candidate.access() >= 0
                    && staticness(candidate.access()) != staticness(handler.access)) {
                continue;
            }
            match = candidate.descriptor();
            matches++;
        }
        return overloads.size() > 1 && matches == 1 ? name + match : null;
    }

    private List<MixinHandlerResignature.ParamInsert> inferBareInjectInserts(
            String owner, String name, MethodNode handler) {
        Type[] handlerArgs = safeArgumentTypes(handler.desc);
        if (handlerArgs == null) return null;
        int callback = MixinHandlerResignature.callbackIndex(handlerArgs);
        if (callback <= 0 || callback != handlerArgs.length - 1
                || MixinHandlerResignature.hasUnsafeParamAnnotations(handler)) {
            return null;
        }
        List<Type> captured = Arrays.asList(Arrays.copyOf(handlerArgs, callback));
        List<List<MixinHandlerResignature.ParamInsert>> matches = new ArrayList<>();
        boolean alreadyValid = false;
        Set<String> seen = new HashSet<>();
        for (FuzzyMethodResolver.MethodInfo candidate : targetMethods.getDeclaredMethods(owner)) {
            if (!candidate.name().equals(name)
                    || !callbackMatchesReturn(handlerArgs[callback],
                            returnDescriptor(candidate.descriptor()))) {
                continue;
            }
            if (!seen.add(candidate.name() + candidate.descriptor())) continue;
            Type[] targetArgs = safeArgumentTypes(candidate.descriptor());
            if (targetArgs == null) continue;
            if (captured.equals(Arrays.asList(targetArgs))) {
                alreadyValid = true;
                continue;
            }
            List<MixinHandlerResignature.ParamInsert> inserts =
                    inferCompleteInsertions(captured, Arrays.asList(targetArgs));
            if (inserts != null && !inserts.isEmpty()
                    && inserts.size() <= MAX_INSERTED_PARAMETERS) {
                matches.add(inserts);
            }
        }
        return !alreadyValid && matches.size() == 1 ? matches.get(0) : null;
    }

    private List<MixinHandlerResignature.ParamInsert> callMirroringHandlerInserts(
            MethodNode handler, String injectorDesc, ParsedSelector selector,
            List<MixinHandlerResignature.ParamInsert> targetInserts) {
        int receiverOffset = callMirroringReceiverOffset(handler, selector);
        if (receiverOffset < 0) return null;
        // Sugar after the mirrored arguments moves with them; any other Mixin parameter annotation keeps the old point.
        if (callMirroringSugar(handler, injectorDesc, selector) == null) return null;

        List<MixinHandlerResignature.ParamInsert> shifted = new ArrayList<>();
        for (MixinHandlerResignature.ParamInsert insert : targetInserts) {
            shifted.add(new MixinHandlerResignature.ParamInsert(
                    insert.paramIndex() + receiverOffset, insert.typeDescriptor()));
        }
        return shifted;
    }

    /** The sugar of a handler that mirrors {@code selector}'s call, or null when a parameter annotation stops the retype. */
    private static MixinForwardedArguments.Sugar callMirroringSugar(MethodNode handler, String injectorDesc,
            ParsedSelector selector) {
        int receiverOffset = callMirroringReceiverOffset(handler, selector);
        Type[] oldArgs = safeArgumentTypes(selector.descriptor());
        if (receiverOffset < 0 || oldArgs == null) return null;
        return MixinForwardedArguments.sugar(handler,
                MixinForwardedArguments.firstSugarParameter(injectorDesc, receiverOffset, oldArgs.length));
    }

    /** Whether each argument the sugar captures is one argument of every host method it injects into that makes the call. */
    private boolean sugarCapturesResolve(MixinForwardedArguments.Sugar sugar, AnnotationNode injector, Set<String> mixinOwners,
            String callOwner, String callName, String callDesc) {
        if (sugar.captures().isEmpty()) return true;
        // Without such a method in the host's code the captures are unproven, so the handler keeps its point.
        List<MethodNode> injected = injectedHostMethods(injector, mixinOwners, callOwner, callName, callDesc);
        if (injected == null || injected.isEmpty()) return false;
        // A selector with a descriptor matches only a host method with the mod's arguments, which proves their order.
        boolean descriptorProven = selectorsNameDescriptors(injector);
        for (MethodNode method : injected) {
            if (!MixinForwardedArguments.capturesResolve(sugar.captures(), method.desc, (method.access & Opcodes.ACC_STATIC) != 0,
                    descriptorProven)) {
                return false;
            }
        }
        return true;
    }

    /** Whether every method the injector names carries a descriptor. */
    private static boolean selectorsNameDescriptors(AnnotationNode injector) {
        for (OuterSelectorSite site : outerSelectorSites(List.of(injector))) {
            if (site.selector().indexOf('(') < 0) return false;
        }
        return true;
    }

    /** The host methods the injector names that make the call, or null when a selector is a pattern this cannot follow. */
    private List<MethodNode> injectedHostMethods(AnnotationNode injector, Set<String> mixinOwners, String callOwner,
            String callName, String callDesc) {
        List<MethodNode> found = new ArrayList<>();
        for (OuterSelectorSite site : outerSelectorSites(List.of(injector))) {
            String selector = site.selector();
            if (selector.indexOf('*') >= 0) return null;
            List<String> classes = new ArrayList<>(mixinOwners);
            if (selector.startsWith("L") && selector.indexOf(';') > 1) {
                classes = List.of(selector.substring(1, selector.indexOf(';')));
                selector = selector.substring(selector.indexOf(';') + 1);
            }
            int paren = selector.indexOf('(');
            String name = paren < 0 ? selector : selector.substring(0, paren);
            String desc = paren < 0 ? null : selector.substring(paren);
            for (String target : classes) {
                ClassNode host = hostCode.apply(target);
                if (host == null) continue;
                for (MethodNode method : host.methods) {
                    if (method.name.equals(name) && (desc == null || method.desc.equals(desc))
                            && makesCall(method, callOwner, callName, callDesc)) {
                        found.add(method);
                    }
                }
            }
        }
        return found;
    }

    private static boolean makesCall(MethodNode method, String owner, String name, String desc) {
        if (method.instructions == null) return false;
        for (var insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(owner) && call.name.equals(name)
                    && call.desc.equals(desc)) {
                return true;
            }
        }
        return false;
    }

    /** 1 when the handler takes the call's receiver before its arguments, 0 when it takes only the arguments, or -1. */
    private static int callMirroringReceiverOffset(MethodNode handler, ParsedSelector selector) {
        Type[] handlerArgs = safeArgumentTypes(handler.desc);
        Type[] oldArgs = safeArgumentTypes(selector.descriptor());
        if (handlerArgs == null || oldArgs == null) return -1;
        Type ownerType = Type.getObjectType(selector.owner());
        if (handlerArgs.length >= oldArgs.length + 1
                && handlerArgs[0].equals(ownerType)
                && argsMatch(handlerArgs, 1, oldArgs)) {
            return 1;
        }
        return handlerArgs.length >= oldArgs.length && argsMatch(handlerArgs, 0, oldArgs) ? 0 : -1;
    }

    private boolean zeroCaptureInjectIsIndependent(
            MethodNode handler, AnnotationNode inject, String oldTargetDesc) {
        Type[] args = safeArgumentTypes(handler.desc);
        if (args == null || MixinHandlerResignature.callbackIndex(args) != 0 || args.length != 1) {
            return false;
        }
        if (!callbackMatchesReturn(args[0], returnDescriptor(oldTargetDesc))) return false;
        if (annotationValue(inject, "slice") != null || annotationValue(inject, "locals") != null) {
            return false;
        }
        List<AnnotationNode> ats = collectAtAnnotations(inject);
        if (ats.isEmpty()) return false;
        for (AnnotationNode at : ats) {
            String value = annotationString(at, "value");
            if (value == null || !ZERO_CAPTURE_POINTS.contains(value.toUpperCase(Locale.ROOT))) {
                return false;
            }
            if (annotationValue(at, "target") != null || annotationValue(at, "ordinal") != null) {
                return false;
            }
        }
        return true;
    }

    private static List<MixinHandlerResignature.ParamInsert> inferPureInsertions(
            String oldDesc, String newDesc) {
        Type[] oldArgs = safeArgumentTypes(oldDesc);
        Type[] newArgs = safeArgumentTypes(newDesc);
        if (oldArgs == null || newArgs == null || newArgs.length <= oldArgs.length
                || !Type.getReturnType(oldDesc).equals(Type.getReturnType(newDesc))) {
            return null;
        }
        return inferCompleteInsertions(Arrays.asList(oldArgs), Arrays.asList(newArgs));
    }

    private static List<MixinHandlerResignature.ParamInsert> inferCompleteInsertions(
            List<Type> oldArgs, List<Type> newArgs) {
        if (oldArgs.isEmpty()) {
            List<MixinHandlerResignature.ParamInsert> inserts = new ArrayList<>();
            for (Type type : newArgs) {
                inserts.add(new MixinHandlerResignature.ParamInsert(0, type.getDescriptor()));
            }
            return inserts;
        }
        List<int[]> alignments = uniqueAlignments(oldArgs, newArgs, true);
        if (alignments.size() != 1) return null;
        return insertionsFromAlignment(oldArgs.size(), newArgs, alignments.get(0), true);
    }

    /** Finds at most two alignments. Two is enough to prove ambiguity. */
    private static List<int[]> uniqueAlignments(
            List<Type> oldArgs, List<Type> newArgs, boolean allowTrailing) {
        List<int[]> out = new ArrayList<>(2);
        int[] positions = new int[oldArgs.size()];
        collectAlignments(oldArgs, newArgs, 0, 0, positions, out, allowTrailing);
        return out;
    }

    private static void collectAlignments(List<Type> oldArgs, List<Type> newArgs,
            int oldIndex, int newIndex, int[] positions, List<int[]> out,
            boolean allowTrailing) {
        if (out.size() >= 2) return;
        if (oldIndex == oldArgs.size()) {
            if (allowTrailing || newIndex == newArgs.size()) {
                out.add(Arrays.copyOf(positions, positions.length));
            }
            return;
        }
        int remainingOld = oldArgs.size() - oldIndex;
        for (int i = newIndex; i <= newArgs.size() - remainingOld; i++) {
            if (!oldArgs.get(oldIndex).equals(newArgs.get(i))) continue;
            positions[oldIndex] = i;
            collectAlignments(oldArgs, newArgs, oldIndex + 1, i + 1,
                    positions, out, allowTrailing);
            if (out.size() >= 2) return;
        }
    }

    private static List<MixinHandlerResignature.ParamInsert> insertionsFromAlignment(
            int oldSize, List<Type> newArgs, int[] positions, boolean includeTrailing) {
        List<MixinHandlerResignature.ParamInsert> inserts = new ArrayList<>();
        int oldIndex = 0;
        int nextMatch = positions.length == 0 ? newArgs.size() : positions[0];
        for (int newIndex = 0; newIndex < newArgs.size(); newIndex++) {
            if (oldIndex < positions.length && newIndex == nextMatch) {
                oldIndex++;
                nextMatch = oldIndex < positions.length ? positions[oldIndex] : Integer.MAX_VALUE;
            } else if (includeTrailing || oldIndex < oldSize) {
                inserts.add(new MixinHandlerResignature.ParamInsert(
                        oldIndex, newArgs.get(newIndex).getDescriptor()));
            }
        }
        return inserts;
    }

    private static void applyDecision(MethodNode handler, List<Object> values, int valueIndex,
            SelectorDecision decision, MutableScan scan) {
        if (decision == null) return;
        if (decision.wakes() && decision.handlerInserts().isEmpty()) {
            scan.pending.add(new WakingSelectorRepair(handler, values, valueIndex, decision.replacement()));
            scan.selectorRepairs++;
            return;
        }
        if (decision.handlerInserts().isEmpty()) {
            if (decision.replacement() != null
                    && !decision.replacement().equals(values.get(valueIndex))) {
                values.set(valueIndex, decision.replacement());
                scan.selectorChanged = true;
                scan.selectorRepairs++;
            }
            return;
        }
        scan.pending.add(new CoupledRepair(
                handler, values, valueIndex, decision.replacement(), decision.handlerInserts(), decision.forwarding()));
        if (decision.replacement() != null) scan.selectorRepairs++;
    }

    private static Set<String> mixinOwners(ClassNode classNode) {
        Set<String> owners = new LinkedHashSet<>();
        for (List<AnnotationNode> annotations : annotationLists(classNode)) {
            for (AnnotationNode annotation : annotations) {
                if (!MIXIN.equals(annotation.desc) || annotation.values == null) continue;
                for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
                    String key = String.valueOf(annotation.values.get(i));
                    Object value = annotation.values.get(i + 1);
                    if ("value".equals(key) && value instanceof List<?> types) {
                        for (Object entry : types) {
                            if (entry instanceof Type type) owners.add(type.getInternalName());
                        }
                    } else if ("targets".equals(key) && value instanceof List<?> names) {
                        for (Object entry : names) {
                            if (entry instanceof String name) owners.add(name.replace('.', '/'));
                        }
                    }
                }
            }
        }
        return owners;
    }

    private static boolean mixinRemapDisabled(ClassNode classNode) {
        for (List<AnnotationNode> annotations : annotationLists(classNode)) {
            for (AnnotationNode annotation : annotations) {
                if (MIXIN.equals(annotation.desc) && remapDisabled(annotation)) return true;
            }
        }
        return false;
    }

    private static List<AnnotationNode> collectAtAnnotations(AnnotationNode injector) {
        List<AnnotationNode> out = new ArrayList<>();
        collectAtAnnotations(injector, out, false);
        return out;
    }

    private static void collectAtAnnotations(
            AnnotationNode node, List<AnnotationNode> out, boolean includeNode) {
        if (node == null) return;
        if (includeNode && AT.equals(node.desc)) out.add(node);
        if (node.values == null) return;
        for (int i = 1; i < node.values.size(); i += 2) {
            Object value = node.values.get(i);
            if (value instanceof AnnotationNode nested) {
                collectAtAnnotations(nested, out, true);
            } else if (value instanceof List<?> list) {
                for (Object entry : list) {
                    if (entry instanceof AnnotationNode nested) {
                        collectAtAnnotations(nested, out, true);
                    }
                }
            }
        }
    }

    private static boolean callbackMatchesReturn(Type callback, String returnDesc) {
        if (callback == null || callback.getSort() != Type.OBJECT || returnDesc == null) return false;
        String internal = callback.getInternalName();
        return "V".equals(returnDesc)
                ? CALLBACK_INFO.equals(internal)
                : CALLBACK_INFO_RETURNABLE.equals(internal);
    }

    private static boolean argsMatch(Type[] actual, int offset, Type[] expected) {
        if (actual.length < offset + expected.length) return false;
        for (int i = 0; i < expected.length; i++) {
            if (!actual[offset + i].equals(expected[i])) return false;
        }
        return true;
    }

    private static Type[] safeArgumentTypes(String descriptor) {
        try {
            return descriptor == null ? null : Type.getArgumentTypes(descriptor);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String returnDescriptor(String descriptor) {
        try {
            return descriptor == null ? null : Type.getReturnType(descriptor).getDescriptor();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static int staticness(int access) {
        return access >= 0 && (access & Opcodes.ACC_STATIC) != 0 ? 1 : 0;
    }

    private static boolean isInjector(String desc) {
        return INJECTOR_ANNOTATIONS.contains(desc);
    }

    private static boolean remapDisabled(AnnotationNode annotation) {
        return Boolean.FALSE.equals(annotationValue(annotation, "remap"));
    }

    private static boolean isBareMethodName(String value) {
        return value != null && !value.isEmpty() && value.indexOf('(') < 0
                && value.indexOf(';') < 0 && value.indexOf('*') < 0
                && !value.startsWith("<");
    }

    private static String soleOwner(Set<String> owners) {
        return owners.size() == 1 ? owners.iterator().next() : null;
    }

    private static Object annotationValue(AnnotationNode annotation, String key) {
        if (annotation == null || annotation.values == null) return null;
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i))) return annotation.values.get(i + 1);
        }
        return null;
    }

    private static String annotationString(AnnotationNode annotation, String key) {
        Object value = annotationValue(annotation, key);
        return value instanceof String string ? string : null;
    }

    private static void putAnnotationString(AnnotationNode annotation, String key, String value) {
        if (annotation.values == null) annotation.values = new ArrayList<>();
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i))) {
                annotation.values.set(i + 1, value);
                return;
            }
        }
        annotation.values.add(key);
        annotation.values.add(value);
    }

    private static String inferredInvokerName(String methodName) {
        for (String prefix : List.of("invoke", "call")) {
            if (methodName.startsWith(prefix) && methodName.length() > prefix.length()) {
                String suffix = methodName.substring(prefix.length());
                return Character.toLowerCase(suffix.charAt(0)) + suffix.substring(1);
            }
        }
        return null;
    }

    private static boolean sharesSemanticToken(String a, String b) {
        Set<String> left = semanticTokens(a);
        for (String token : semanticTokens(b)) {
            if (token.length() >= 4 && left.contains(token)) return true;
        }
        return false;
    }

    private static Set<String> semanticTokens(String name) {
        if (name == null) return Set.of();
        String spaced = name.replaceAll("([a-z0-9])([A-Z])", "$1 $2")
                .replace('_', ' ').toLowerCase(Locale.ROOT);
        Set<String> tokens = new HashSet<>();
        for (String token : spaced.split("\\s+")) {
            if (!token.isBlank()) tokens.add(token);
        }
        return tokens;
    }

    private static List<List<AnnotationNode>> annotationLists(MethodNode method) {
        return List.of(
                method.visibleAnnotations != null ? method.visibleAnnotations : List.of(),
                method.invisibleAnnotations != null ? method.invisibleAnnotations : List.of());
    }

    private static List<List<AnnotationNode>> annotationLists(ClassNode classNode) {
        return List.of(
                classNode.visibleAnnotations != null ? classNode.visibleAnnotations : List.of(),
                classNode.invisibleAnnotations != null ? classNode.invisibleAnnotations : List.of());
    }

    /**
     * Whether the Minecraft members a handler body names still exist on the host.
     *
     * <p>Repairing a handler's signature makes Mixin apply it. If the body then reads a field the
     * host removed, a mixin that used to fail to apply becomes a game that crashes later, at
     * whatever moment the feature runs. Deeper and Darker's painting handler is the worked example:
     * its target only gained a leading {@code ServerLevel}, so the signature repair fits, but the
     * body reads {@code Painting.VARIANT_CODEC}, which 26.2 deleted outright.
     *
     * <p>This runs after the main remap, so Retromod's own class moves and member renames have
     * already been applied and a reference that still does not resolve is genuinely gone.
     */
    private boolean bodyMembersResolveOnHost(MethodNode handler) {
        if (targetMethods == null || !targetMethods.isIndexed()) return true;
        if (handler.instructions == null) return true;
        for (var insn : handler.instructions.toArray()) {
            if (insn instanceof FieldInsnNode field) {
                if (!isMissingFromHost(field.owner, field.name, false)) continue;
                LOGGER.debug("Declining Mixin handler repair for {}{}: its body reads {}.{}, "
                        + "which the host no longer declares.",
                        handler.name, handler.desc, field.owner, field.name);
                return false;
            }
            if (insn instanceof MethodInsnNode call) {
                if (!isMissingFromHost(call.owner, call.name, true)) continue;
                LOGGER.debug("Declining Mixin handler repair for {}{}: its body calls {}.{}, "
                        + "which the host no longer declares.",
                        handler.name, handler.desc, call.owner, call.name);
                return false;
            }
        }
        return true;
    }

    /** Drops the repairs that would first let a handler's code run when the class would load something the host lacks. */
    private void declineUnlinkedWakeUps(List<PendingRepair> pending, ClassNode classNode, MixinLinkCheck links) {
        if (pending.stream().noneMatch(PendingRepair::wakesHandler)) return;
        // bodyMembersResolveOnHost matches names only, so it misses a member whose descriptor changed, which throws on first run.
        MixinLinkCheck check = links != null ? links : new MixinLinkCheck(targetMethods, Map.of(), null);
        String missing = check.firstMissingOnHost(classNode);
        if (missing == null) return;
        LOGGER.debug("Declined automatic Mixin repair of the inert handlers in {}: the class would load {}, which the "
                + "host lacks, so their points stay on the old calls", classNode.name, missing);
        pending.removeIf(PendingRepair::wakesHandler);
    }

    /**
     * Whether a member the body names is gone from the host.
     *
     * <p>Only Minecraft's own classes are judged, and only when the host jar actually contains the
     * owner, so a class belonging to the mod or generated by Retromod is left alone. Matching is by
     * name across the whole hierarchy rather than by descriptor, because a descriptor that merely
     * changed is what the repair engines exist to fix. A name that appears nowhere is the case
     * nothing downstream can recover.
     */
    private boolean isMissingFromHost(String owner, String name, boolean isMethod) {
        if (owner == null || !owner.startsWith("net/minecraft/")) return false;
        if (!targetMethods.hasClass(owner)) return false;
        return isMethod
                ? !targetMethods.hasMethodName(owner, name)
                : !targetMethods.hasFieldName(owner, name);
    }

    private interface PendingRepair {
        MethodNode handler();

        boolean apply();

        /** Whether the handler found nothing before, so this repair is what first runs its code. */
        default boolean wakesHandler() {
            return false;
        }
    }

    private record CoupledRepair(MethodNode handler, List<Object> values, int valueIndex,
            String replacement, List<MixinHandlerResignature.ParamInsert> inserts,
            MixinForwardedArguments.Plan forwarding) implements PendingRepair {
        @Override
        public boolean wakesHandler() {
            return forwarding != null && forwarding.wakesHandler();
        }

        @Override
        public boolean apply() {
            if (!MixinHandlerResignature.insertRawParams(handler, inserts)) return false;
            if (forwarding != null) forwarding.apply(handler);
            if (replacement != null) values.set(valueIndex, replacement);
            return true;
        }
    }

    /** A selector move that wakes a handler without changing it, applied only once the class link check passes. */
    private record WakingSelectorRepair(MethodNode handler, List<Object> values, int valueIndex, String replacement)
            implements PendingRepair {
        @Override
        public boolean wakesHandler() {
            return true;
        }

        @Override
        public boolean apply() {
            values.set(valueIndex, replacement);
            return true;
        }
    }

    private record MultiSelectorCoupledRepair(MethodNode handler,
            List<SelectorReplacement> replacements,
            List<MixinHandlerResignature.ParamInsert> inserts) implements PendingRepair {
        @Override
        public boolean apply() {
            if (!MixinHandlerResignature.insertRawParams(handler, inserts)) return false;
            for (SelectorReplacement replacement : replacements) {
                replacement.values().set(replacement.valueIndex(), replacement.replacement());
            }
            return true;
        }
    }

    private record ArgumentIndexPending(MethodNode handler, MixinArgumentIndexRepair.Plan plan,
            List<Object> values, int valueIndex, String replacement) implements PendingRepair {
        @Override
        public boolean apply() {
            plan.apply(handler);
            if (replacement != null) values.set(valueIndex, replacement);
            return true;
        }
    }

    private record HandlerOnlyRepair(MethodNode handler,
            List<MixinHandlerResignature.ParamInsert> inserts) implements PendingRepair {
        @Override
        public boolean apply() {
            return MixinHandlerResignature.insertRawParams(handler, inserts);
        }
    }

    private record SelectorDecision(String replacement,
            List<MixinHandlerResignature.ParamInsert> handlerInserts,
            MixinForwardedArguments.Plan forwarding, boolean wakes) {
        SelectorDecision(String replacement, List<MixinHandlerResignature.ParamInsert> handlerInserts) {
            this(replacement, handlerInserts, null, false);
        }

        SelectorDecision(String replacement, List<MixinHandlerResignature.ParamInsert> handlerInserts,
                MixinForwardedArguments.Plan forwarding) {
            this(replacement, handlerInserts, forwarding, false);
        }

        /** A selector move alone that first lets the handler run, so it waits for the class link check. */
        static SelectorDecision waking(String replacement) {
            return new SelectorDecision(replacement, List.of(), null, true);
        }
    }

    private record SelectorReplacement(
            List<Object> values, int valueIndex, String replacement) {}

    private record OuterSelectorSite(AnnotationNode injector,
            List<Object> values, int valueIndex, String selector) {}

    private record LiveOuterTarget(String descriptor, int access) {}

    private record MethodChange(String name, String descriptor, int access,
            List<MixinHandlerResignature.ParamInsert> inserts) {}

    private record MethodScan(boolean selectorChanged, int selectorRepairs,
            List<PendingRepair> pending) {}

    private static final class MutableScan {
        boolean selectorChanged;
        int selectorRepairs;
        final List<PendingRepair> pending = new ArrayList<>();
    }

    private record ParsedSelector(String original, String owner, String name, String descriptor) {
        static ParsedSelector parse(String selector) {
            return parse(selector, false);
        }

        /** With {@code constructor}, an owned {@code <init>} parses too, as the call an @At names may be one. */
        static ParsedSelector parse(String selector, boolean constructor) {
            if (selector == null || selector.indexOf('*') >= 0) return null;
            int paren = selector.indexOf('(');
            if (paren <= 0) return null;
            String head = selector.substring(0, paren);
            String desc = selector.substring(paren);
            try {
                Type.getMethodType(desc);
            } catch (RuntimeException e) {
                return null;
            }
            String owner = null;
            String name = head;
            if (head.startsWith("L")) {
                int semi = head.lastIndexOf(';');
                if (semi <= 1 || semi == head.length() - 1) return null;
                owner = head.substring(1, semi);
                name = head.substring(semi + 1);
            }
            boolean ownedConstructor = constructor && owner != null && name.equals("<init>");
            if (name.isEmpty() || (name.startsWith("<") && !ownedConstructor)) return null;
            return new ParsedSelector(selector, owner, name, desc);
        }

        String withMethod(String newName, String newDescriptor) {
            return owner == null
                    ? newName + newDescriptor
                    : "L" + owner + ";" + newName + newDescriptor;
        }
    }
}
