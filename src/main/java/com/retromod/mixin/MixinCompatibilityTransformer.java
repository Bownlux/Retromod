/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux
 */
package com.retromod.mixin;

import com.retromod.core.RetromodTransformer;
import com.retromod.util.RetromodLog;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.regex.*;

/** Updates Mixin annotations and handlers after their Minecraft targets change. */
public final class MixinCompatibilityTransformer {
    
    private static final Logger LOGGER = LoggerFactory.getLogger("retromod-mixin");

    // Mixin annotation descriptors
    private static final String INJECT_DESC = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    private static final String REDIRECT_DESC = "Lorg/spongepowered/asm/mixin/injection/Redirect;";
    private static final String MODIFY_ARG_DESC = "Lorg/spongepowered/asm/mixin/injection/ModifyArg;";
    private static final String MODIFY_VAR_DESC = "Lorg/spongepowered/asm/mixin/injection/ModifyVariable;";
    private static final String AT_DESC = "Lorg/spongepowered/asm/mixin/injection/At;";
    private static final String MIXIN_DESC = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final String SHADOW_DESC = "Lorg/spongepowered/asm/mixin/Shadow;";
    private static final String OVERWRITE_DESC = "Lorg/spongepowered/asm/mixin/Overwrite;";
    private static final String ACCESSOR_DESC = "Lorg/spongepowered/asm/mixin/gen/Accessor;";
    private static final String INVOKER_DESC = "Lorg/spongepowered/asm/mixin/gen/Invoker;";
    private static final String MUTABLE_DESC = "Lorg/spongepowered/asm/mixin/Mutable;";
    private static final Pattern ACCESSOR_NAME_PATTERN = Pattern.compile(
            "^(get|is|set)(([A-Z])(.*?))(_\\$md.*)?$");
    private static final String AMBIGUOUS_RENAME = "\0AMBIGUOUS";
    /** MixinExtras keeps injector annotations under this package. */
    private static final String MIXINEXTRAS_INJECTOR_PREFIX = "Lcom/llamalad7/mixinextras/injector/";
    
    private final RetromodTransformer transformer;

    /** The selector tables built from the method redirects one mod takes, and the view they were built for. */
    private record SelectorTables(Object view, Map<String, String> methodTargetRedirects,
            Map<String, Map<String, String>> ownerScopedRenames) {}

    // Rebuilt when the transformer's view changes: one instance can serve several mods, each with its own chain.
    private volatile SelectorTables tables;

    // Fabric transforms mixin classes in parallel, so this per-class scratch state cannot be shared.
    private final ThreadLocal<Set<String>> currentTargetOwners =
            ThreadLocal.withInitial(HashSet::new);

    public MixinCompatibilityTransformer(RetromodTransformer transformer) {
        this.transformer = transformer;
        tables = buildMixinRedirects(transformer.registrationView());
    }

    /** The selector tables for the mod being transformed now. */
    private SelectorTables tables() {
        Object view = transformer.registrationView();
        SelectorTables current = tables;
        if (current.view() != view) {
            current = buildMixinRedirects(view);
            tables = current;
        }
        return current;
    }

    // Convert bytecode redirects into the string format used by Mixin.
    private SelectorTables buildMixinRedirects(Object view) {
        Map<String, String> methodTargetRedirects = new HashMap<>();
        Map<String, Map<String, String>> ownerScopedRenames = new HashMap<>();
        Map<RetromodTransformer.MethodKey, RetromodTransformer.MethodTarget> redirects = transformer.getMethodRedirects();
        for (var key : redirects.keySet()) {
            // The redirect the current mod's own chain registered, or none.
            var target = redirects.get(key);
            if (target == null) continue;
            // A redirect into one of Retromod's static adapters rewrites the mod's call sites.
            // Minecraft code never calls the adapter and the target class has no member by its
            // name, so a selector or @Shadow renamed after it could never resolve. A class that
            // was itself replaced by a Retromod stand-in is different: mixins follow it there.
            if (target.owner().startsWith("com/retromod/")
                    && !target.owner().equals(transformer.getClassRedirects().get(key.owner()))) {
                continue;
            }
            // Nor does a Minecraft class Retromod rebuilds inside each mod: Minecraft's code never calls that copy.
            if (key.owner().startsWith("net/minecraft/") && isRebuiltClass(target.owner())) continue;

            String oldRef = key.name();
            String newRef = target.name();

            // An owner or name change is safe to apply to a fully qualified target.
            // Descriptor-only bridges may refer to a real overload and stay untouched.
            String oldFull = "L" + key.owner() + ";" + key.name() + key.desc();
            String newFull = "L" + target.owner() + ";" + target.name() + target.desc();
            boolean ownerOrNameChanged = !key.owner().equals(target.owner()) || !oldRef.equals(newRef);
            if (ownerOrNameChanged) {
                methodTargetRedirects.put(oldFull, newFull);
            }

            // Bare selectors can use same-owner renames when the target class is known.
            if (!oldRef.equals(newRef) && key.owner().equals(target.owner())) {
                ownerScopedRenames.computeIfAbsent(key.owner(), k -> new HashMap<>())
                        .merge(oldRef, newRef, (a, b) -> a.equals(b) ? a : AMBIGUOUS_RENAME);
            }

            // Owner-free names are safe only when the mapping name is globally unique.
            if (!oldRef.equals(newRef) && isGloballyUniqueName(oldRef)) {
                methodTargetRedirects.put(oldRef, newRef);
            }
        }

        LOGGER.debug("Prepared {} Mixin target redirects", methodTargetRedirects.size());
        return new SelectorTables(view, methodTargetRedirects, ownerScopedRenames);
    }

    /** A globally-unique obfuscated name ({@code method_XXXX} / SRG {@code m_NNNNN_}), safe as an owner-agnostic redirect key. */
    private static boolean isGloballyUniqueName(String name) {
        return name.startsWith("method_")
                || (name.startsWith("m_") && name.endsWith("_") && name.length() > 3);
    }
    
    /** Updates one Mixin class and returns the original bytes when nothing changed. */
    public byte[] transformMixinClass(byte[] classBytes) {
        ClassReader reader = new ClassReader(classBytes);
        ClassNode classNode = new ClassNode();
        reader.accept(classNode, 0);

        boolean modified = false;

        if (!isMixinClass(classNode)) {
            return classBytes;
        }

        currentTargetOwners.get().clear();

        LOGGER.debug("Transforming Mixin class: {}", classNode.name);

        // A field redirect may move a static field to a different class. Move a matching
        // accessor mixin before the ordinary annotation pass records its target owner.
        modified |= transformAccessorOwnerMove(classNode);

        // Some mixins add state outside their handlers, so the whole mixin must
        // be skipped instead of deleting only its injection methods.
        if (MixinBlocklist.isFullStrip(classNode.name)) {
            if (neutralizeMixin(classNode)) {
                ClassWriter w = new ClassWriter(0);
                classNode.accept(w);
                LOGGER.debug(RetromodLog.DETAIL, "Disabled Mixin {} because Retromod's mixin blocklist names it. Its "
                    + "changes to the game are not applied.", classNode.name);
                return w.toByteArray();
            }
        }

        // A removed target cannot accept a mixin, but the rest of the mod may still work.
        String removedTarget = mixinTargetsRemovedClass(classNode);
        if (removedTarget != null && neutralizeMixin(classNode)) {
            ClassWriter w = new ClassWriter(0);
            classNode.accept(w);
            LOGGER.debug(RetromodLog.DETAIL, "Disabled Mixin {} because target {} no longer exists. "
                    + "Its changes to the game are not applied.",
                    classNode.name, removedTarget);
            return w.toByteArray();
        }

        // Curated handlers with incompatible local layouts are safer to remove.
        Set<String> blockedMethods = MixinBlocklist.methodsToStrip(classNode.name);
        if (blockedMethods != null) {
            int before = classNode.methods.size();
            if (blockedMethods.isEmpty()) {
                // Keep constructors and helpers when only injector handlers are blocked.
                classNode.methods.removeIf(MixinCompatibilityTransformer::hasInjectorAnnotation);
            } else {
                // An entry is a bare name, or a name with its descriptor when a later version of
                // the same mod reuses the name for a handler that still works.
                classNode.methods.removeIf(m -> blockedMethods.contains(m.name)
                        || blockedMethods.contains(m.name + m.desc));
            }
            int removed = before - classNode.methods.size();
            if (removed > 0) {
                modified = true;
                LOGGER.debug(RetromodLog.DETAIL, "Removed {} handler(s) that Retromod's mixin blocklist names from {}. "
                        + "Their changes to the game are not applied.", removed, classNode.name);
            }
        }

        // @Mixin can be stored in either annotation list.
        for (List<AnnotationNode> annotations : List.of(
                classNode.visibleAnnotations != null ? classNode.visibleAnnotations : List.<AnnotationNode>of(),
                classNode.invisibleAnnotations != null ? classNode.invisibleAnnotations : List.<AnnotationNode>of())) {
            for (AnnotationNode annotation : annotations) {
                if (MIXIN_DESC.equals(annotation.desc)) {
                    modified |= transformMixinAnnotation(annotation, classNode.name);
                }
            }
        }

        // Parameter repairs only apply after the 1.21.5 method refactor.
        boolean refactorHost = has1215Refactor();
        List<MethodNode> resignTargets = new ArrayList<>();
        List<List<MixinHandlerResignature.ParamInsert>> resignInserts = new ArrayList<>();
        List<MixinHandlerResignature.DriftRepair> driftRepairs = new ArrayList<>();
        for (MethodNode method : classNode.methods) {
            modified |= transformMethodAnnotations(method);
            if (!refactorHost) continue;
            // Repair annotation selectors before changing the matching handler.
            modified |= MixinHandlerResignature.rewriteAnnotationDrift(method);
            List<MixinHandlerResignature.ParamInsert> ins = MixinHandlerResignature.injectSignatureChange(method);
            if (ins != null) { resignTargets.add(method); resignInserts.add(ins); }
            // Apply bytecode repairs later, during guarded frame recomputation.
            driftRepairs.addAll(MixinHandlerResignature.detectRedirectDrift(classNode.name, method));
            driftRepairs.addAll(MixinHandlerResignature.detectOverwriteDrift(method));
        }

        List<ShadowFieldRename> shadowFieldRenames = new ArrayList<>();
        for (FieldNode field : classNode.fields) {
            String oldName = field.name;
            boolean fieldModified = transformFieldAnnotations(field);
            modified |= fieldModified;
            if (fieldModified && !oldName.equals(field.name)) {
                shadowFieldRenames.add(new ShadowFieldRename(oldName, field.name, field.desc));
            }
        }
        if (!shadowFieldRenames.isEmpty()) {
            rewriteShadowFieldReferences(classNode, shadowFieldRenames);
        }

        if (!modified && resignTargets.isEmpty() && driftRepairs.isEmpty()) {
            return classBytes;
        }

        // Keep a valid annotation-only fallback in case frame recomputation fails.
        ClassWriter annWriter = new ClassWriter(0);
        classNode.accept(annWriter);
        byte[] annotationOnly = annWriter.toByteArray();
        return reemitWithResignatures(classNode, resignTargets, resignInserts, driftRepairs, annotationOnly);
    }

    /** Applies handler repairs and falls back to valid annotation-only bytes on failure. */
    private byte[] reemitWithResignatures(ClassNode classNode, List<MethodNode> targets,
            List<List<MixinHandlerResignature.ParamInsert>> inserts,
            List<MixinHandlerResignature.DriftRepair> driftRepairs, byte[] fallbackBytes) {
        if (targets.isEmpty() && driftRepairs.isEmpty()) return fallbackBytes;
        try {
            int applied = 0;
            for (int i = 0; i < targets.size(); i++) {
                if (MixinHandlerResignature.insertParams(targets.get(i), inserts.get(i))) applied++;
            }
            // A call-site selector and its matching handler must change together.
            for (MixinHandlerResignature.DriftRepair d : driftRepairs) {
                if (d.apply()) applied++;
            }
            if (applied == 0) return fallbackBytes;
            ClassWriter cw = new com.retromod.util.SafeClassWriter(ClassWriter.COMPUTE_FRAMES);
            classNode.accept(cw);
            byte[] out = cw.toByteArray();
            LOGGER.debug(RetromodLog.DETAIL, "Repaired {} changed Mixin handler(s) or call site(s) in {}",
                    applied, classNode.name);
            return out;
        } catch (Throwable t) {
            LOGGER.debug("Could not verify repaired handlers in {} ({}). Keeping the safe fallback.",
                    classNode.name, t.toString());
            return fallbackBytes;
        }
    }

    /**
     * Whether a surviving intermediary name means the reference is stale. A pre-26.1 Fabric host
     * runs on intermediary names, so there the same name is the working one and its Mixin must
     * stay.
     */
    private static boolean intermediaryNamesAreStale() {
        return com.retromod.core.RetromodVersion.isUnobfuscatedTarget(
                com.retromod.core.RetromodVersion.TARGET_MC_VERSION);
    }

    /** Returns whether the host includes the 1.21.5 entity and method refactor. */
    private boolean has1215Refactor() {
        return com.retromod.core.RetromodVersion.compareMcVersions(
                com.retromod.core.RetromodVersion.TARGET_MC_VERSION, "1.21.5") >= 0;
    }

    /** Returns whether the host saves entities and block entities through ValueIO, which 1.21.6 introduced. */
    private boolean hasValueIo() {
        return com.retromod.core.RetromodVersion.compareMcVersions(
                com.retromod.core.RetromodVersion.TARGET_MC_VERSION, "1.21.6") >= 0;
    }

    /**
     * Adapts save-data handlers from {@code CompoundTag} to ValueIO after name
     * remapping. A handler that cannot be repaired is removed instead of
     * leaving a class that fails during Mixin application.
     */
    public byte[] adaptValueIoHandlers(byte[] classBytes) {
        // 1.21.5 still passes a CompoundTag, so its handlers are valid as they are.
        if (!hasValueIo()) return classBytes;
        ClassNode classNode = new ClassNode();
        new ClassReader(classBytes).accept(classNode, 0);
        if (!isMixinClass(classNode)) return classBytes;

        List<MixinValueIoAdapter.Target> targets = MixinValueIoAdapter.collect(classNode);
        // A stale CompoundTag capture cannot receive the host's ValueIO argument.
        List<MethodNode> unrepairable = MixinValueIoAdapter.collectUnrepairable(classNode, targets);
        if (targets.isEmpty() && unrepairable.isEmpty()) return classBytes;

        if (!targets.isEmpty()) {
            // Register the bridge before adapted bytecode can refer to it.
            MixinValueIoAdapter.ensureBridgeRegistered(transformer);
        }

        // Include descriptors so an unrelated overload cannot be removed.
        java.util.Set<String> targetKeys = new java.util.HashSet<>();
        for (MixinValueIoAdapter.Target t : targets) targetKeys.add(t.originalName + t.handler.desc);
        try {
            int applied = MixinValueIoAdapter.apply(classNode, targets);
            if (!unrepairable.isEmpty()) {
                // Identity keeps newly generated adapters with the same name intact.
                classNode.methods.removeIf(unrepairable::contains);
                LOGGER.debug(RetromodLog.DETAIL, "Removed {} save-data handler(s) from {} because they cannot use ValueIO",
                        unrepairable.size(), classNode.name);
            }
            if (applied == 0 && unrepairable.isEmpty()) return classBytes;
            ClassWriter cw = new com.retromod.util.SafeClassWriter(ClassWriter.COMPUTE_FRAMES);
            classNode.accept(cw);
            byte[] out = cw.toByteArray();
            if (applied > 0) {
                LOGGER.debug(RetromodLog.DETAIL, "Adapted {} save-data Mixin handler(s) in {} for ValueIO",
                        applied, classNode.name);
            }
            return out;
        } catch (Throwable t) {
            LOGGER.debug("Could not verify the ValueIO repair in {} ({}). Removing the affected handlers.",
                    classNode.name, t.toString());
            // Start from the original bytes so no partial adapter survives.
            java.util.Set<String> allKeys = new java.util.HashSet<>(targetKeys);
            for (MethodNode m : unrepairable) allKeys.add(m.name + m.desc);
            return MixinValueIoAdapter.stripTargetsFrom(classBytes, allKeys);
        }
    }

    /** Runs the same Mixin pipeline for Forge, NeoForge, and offline transforms. */
    public byte[] stripBlocklistedHandlers(byte[] classBytes) {
        return transformMixinClass(classBytes);
    }

    /**
     * Runs repairs that require final, post-remap Minecraft names.
     *
     * <p>The automatic translator first checks exact declarations in the current Minecraft JAR.
     * Curated legacy member bridges then handle refactors that cannot be inferred from signatures
     * alone. The ValueIO adapter follows because it also matches final Mojang descriptors, and the
     * static ItemStack deferral runs last because it only moves code the other repairs left in place.
     * Keeping this as one entry point prevents runtime, CLI, AOT, and nested-jar paths from quietly
     * gaining different Mixin coverage.
     */
    public byte[] applyPostRemapRepairs(byte[] classBytes) {
        return applyPostRemapRepairs(classBytes, MixinRefmapRepairIndex.empty());
    }

    /** Runs post-remap repairs with exact relationships collected from this archive's refmaps. */
    public byte[] applyPostRemapRepairs(
            byte[] classBytes, MixinRefmapRepairIndex refmapRepairs) {
        AutomaticMixinTranslator automatic =
                new AutomaticMixinTranslator(transformer.getFuzzyResolver());
        // 26.4 moved the built-in registry helpers and the client's command check to new owners; old mixins follow them.
        com.retromod.core.FuzzyMethodResolver host = transformer.getFuzzyResolver();
        // A link check may read a class of a library mod the jar requires, from the libraries linked for this mod.
        com.retromod.core.RequiredLibraries libraries = transformer.requiredLibraries();
        byte[] moved = MixinCommandCheckRetarget.apply(MixinRegistryBuilderRetarget.apply(declineTargetKindChanges(classBytes),
                host, transformer.getClassRedirectsForCurrentMod(), RetromodTransformer::readCurrentJarClassForAdapter,
                libraries), host);
        byte[] migrated = migrateRemovedFieldAccessors(moved);
        MixinLinkCheck links = host != null && host.isIndexed() ? new MixinLinkCheck(host,
                transformer.getClassRedirectsForCurrentMod(), RetromodTransformer::readCurrentJarClassForAdapter,
                libraries) : null;
        byte[] translated = automatic.translate(migrated, refmapRepairs, links);
        // Curated bridges run before the generic host-drift repair, so an exact, verified repair
        // (such as the Double Hotbar HUD mixin) keeps its shape and the generic pass only fills in
        // what no curated bridge claims.
        byte[] bridged = applyLegacyMemberBridges(translated);
        // 26.4 registers the vanilla commands in a static callback; an old hook on the Commands constructor moves there,
        // before the next pass could fit it to the new constructor, which has no dispatcher to read.
        bridged = MixinCommandsRetarget.apply(bridged, host, links);
        // 26.4 replaced performCommand, finishParsing and locateStructure; an old hook on one is rebuilt on the new shape.
        bridged = MixinCommandHooks264.apply(bridged, host, links, transformer.getSyntheticClasses()::containsKey);
        // Before the drift repair, which would remove a sugar handler whose target dropped a parameter it reads.
        bridged = MixinSuppliedArguments.apply(bridged, host, links);
        // 26.3's features take the level, generator, random and origin where they took a context; a hook on place follows.
        bridged = MixinFeatureContextUnpack.apply(bridged, host, links);
        // 26.4's GUI draws take a GuiPipeline; a point on the old draw follows it.
        bridged = MixinGuiPipelineCalls.apply(bridged, host, links);
        // A point on a game call 26.4 replaced with a JDK call of the same shape (Mth.clamp) follows the call.
        bridged = MixinMovedCallPoints.apply(bridged, host, links);
        // 26.4 draws the transparency stages' clouds once in a cloud pass; a condition on 26.3's per-stage draw moves there.
        bridged = MixinCloudPassRetarget.apply(bridged, host, links);
        // 26.4 swapped two locals of SoundEngine.play and NeoForge 26.4.1 moved its body; a capture follows both,
        // and an unread callback is matched to what the method returns.
        bridged = MixinCapturedLocalOrder.apply(bridged, host);
        // The jar's own classes let a repair check what the mixin's code would load with it.
        bridged = new MixinHostDriftRepair(transformer.getFuzzyResolver(),
                transformer.getMethodRedirects(), transformer.getClassRedirectsForCurrentMod(),
                RetromodTransformer::readCurrentJarClassForAdapter, libraries).apply(bridged);
        // Mixin refuses any instance handler on a method that became static, as 26.4's Commands.performCommand did.
        bridged = MixinStaticTargetHandlers.apply(bridged, host, links);
        // Again after it, for an older Gui mixin the drift repair has just moved onto Hud.
        bridged = MixinSuppliedArguments.apply(bridged, host, links);
        bridged = retargetLambdaInjections(bridged);
        bridged = bridgeShadowFields(bridged, links);
        return fallBackMissingAccessors(gateMissingShadows(
                softenMissingTargetMethods(softenMissingNewSites(deferStaticItemStacks(adaptValueIoHandlers(bridged))))));
    }

    /** Sends a class mixin's shadow of a removed field through the bridge the mod's own code uses, before the shadow gate judges it. */
    public byte[] bridgeShadowFields(byte[] classBytes) {
        return bridgeShadowFields(classBytes, null);
    }

    private byte[] bridgeShadowFields(byte[] classBytes, MixinLinkCheck links) {
        com.retromod.core.FuzzyMethodResolver host = transformer.getFuzzyResolver();
        // An older mod's shadows reached it through a refmap and older shims, so its mixin stays as Mixin leaves it.
        if (classBytes == null || host == null || !host.isIndexed() || builtBeforeUnobfuscatedHost()) return classBytes;
        ClassNode outline = new ClassNode();
        new ClassReader(classBytes).accept(outline, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        if (!isMixinClass(outline) || outline.fields.isEmpty()) return classBytes;
        ClassNode classNode = new ClassNode();
        new ClassReader(classBytes).accept(classNode, 0);
        if (!MixinBridgedMembers.bridgeShadowFields(classNode, host, MixinBridgedMembers.of(transformer), links)) return classBytes;
        // Each access becomes a call that leaves the stack as it was, so the frames still hold.
        ClassWriter cw = new ClassWriter(0);
        classNode.accept(cw);
        return cw.toByteArray();
    }

    /** Gives an accessor whose game member is gone a body of its own, after every repair has run. */
    public byte[] fallBackMissingAccessors(byte[] classBytes) {
        // Left abstract, it fails its whole interface mixin and the first call throws AbstractMethodError.
        com.retromod.core.FuzzyMethodResolver host = transformer.getFuzzyResolver();
        if (classBytes == null || host == null || !host.isIndexed()) return classBytes;
        ClassNode outline = new ClassNode();
        new ClassReader(classBytes).accept(outline, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        if (!isInterfaceMixin(outline)) return classBytes;
        ClassNode classNode = new ClassNode();
        new ClassReader(classBytes).accept(classNode, 0);
        // A mod built for 26.1 or later names members as the unobfuscated host does, with no refmap in between.
        List<String> bridges = MixinMissingAccessorFallback.apply(classNode, host,
                builtBeforeUnobfuscatedHost() ? null : MixinBridgedMembers.of(transformer),
                builtForUnobfuscatedHost() ? exactNames(host) : null);
        if (bridges.isEmpty()) return classBytes;
        // The new bodies call these bridges, so they travel with the mod.
        for (String bridge : bridges) {
            com.retromod.core.SyntheticEmbedder.registerClassResource(transformer, bridge, RetromodTransformer.class);
        }
        // The bodies have no branches, so they need no stack map frames.
        ClassWriter cw = new ClassWriter(0);
        classNode.accept(cw);
        return cw.toByteArray();
    }

    /** Whether the mod being transformed declares 26.1 or later, so its member names are the host's own. */
    private boolean builtForUnobfuscatedHost() {
        String source = transformer.getModSourceVersion();
        return source != null && com.retromod.core.RetromodVersion.compareMcVersions(source, "26.1") >= 0;
    }

    /** Whether the newest version the mod's jar shows is before 26.1; a mod that shows none is not counted as older. */
    private boolean builtBeforeUnobfuscatedHost() {
        String build = transformer.getModBuildVersion();
        return build != null && com.retromod.core.RetromodVersion.compareMcVersions(build, "26.1") < 0;
    }

    /** When a missing name proves an accessor's member gone, or null where only a missing type does. */
    private MixinMissingAccessorFallback.ExactNames exactNames(com.retromod.core.FuzzyMethodResolver host) {
        // 26.3 and older hosts keep the type rule, so a mod built for them keeps its accessors exactly as before.
        if (com.retromod.core.RetromodVersion.compareMcVersions(com.retromod.core.RetromodVersion.TARGET_MC_VERSION, "26.4") < 0) {
            return null;
        }
        // NeoForge and Forge patch fields into vanilla classes; a vanilla index, as the offline CLI has, lacks them.
        if (!indexHasLoaderPatches(host)) return null;
        java.nio.file.Path jar = transformer.getModSourceJar();
        return new MixinMissingAccessorFallback.ExactNames(name -> MixinAddedMembers.adds(jar, name));
    }

    /** Whether the host index shows the loader's own patches to vanilla classes; Fabric patches none. */
    private static boolean indexHasLoaderPatches(com.retromod.core.FuzzyMethodResolver host) {
        if (!com.retromod.util.McReflect.isNeoForge() && !com.retromod.util.McReflect.isForgeTarget()) return true;
        // Both loaders patch their extension interface onto Item, so a patched jar shows one of theirs there.
        return host.directSupertypes("net/minecraft/world/item/Item").stream()
                .anyMatch(type -> type.startsWith("net/neoforged/") || type.startsWith("net/minecraftforge/"));
    }

    /** Moves an injection whose call the host moved into a lambda of the same method there, when the handler allows it. */
    public byte[] retargetLambdaInjections(byte[] classBytes) {
        if (classBytes == null) return null;
        ClassNode outline = new ClassNode();
        new ClassReader(classBytes).accept(outline, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        if (!isMixinClass(outline)) return classBytes;
        ClassNode classNode = new ClassNode();
        // Frames are rebuilt, since a moved handler's arguments change; Mixin never loads the mixin class itself.
        new ClassReader(classBytes).accept(classNode, ClassReader.SKIP_FRAMES);
        if (!MixinLambdaRetarget.apply(classNode, com.retromod.core.ClassResourceInspector::readWithCode)) return classBytes;
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS) {
            @Override
            protected String getCommonSuperClass(String first, String second) {
                return "java/lang/Object";
            }
        };
        classNode.accept(cw);
        return cw.toByteArray();
    }

    /** Lets an injector with an explicit require fail softly where no target method still constructs what it selects. */
    public byte[] softenMissingNewSites(byte[] classBytes) {
        if (classBytes == null) return null;
        ClassNode outline = new ClassNode();
        new ClassReader(classBytes).accept(outline, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        if (!isMixinClass(outline) || !MixinMissingNewSite.apply(outline, com.retromod.core.ClassResourceInspector::readWithCode)) {
            return classBytes;
        }
        // Only handler annotations changed, so the full class is read again and given them.
        ClassNode classNode = new ClassNode();
        new ClassReader(classBytes).accept(classNode, 0);
        for (int i = 0; i < classNode.methods.size(); i++) {
            classNode.methods.get(i).visibleAnnotations = outline.methods.get(i).visibleAnnotations;
        }
        ClassWriter cw = new ClassWriter(0);
        classNode.accept(cw);
        return cw.toByteArray();
    }

    /** Lets a MixinExtras injector fail softly where no target on the host still declares the method it selects. */
    public byte[] softenMissingTargetMethods(byte[] classBytes) {
        if (classBytes == null) return null;
        ClassNode outline = new ClassNode();
        new ClassReader(classBytes).accept(outline, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        if (!isMixinClass(outline)
                || !MixinMissingTargetMethods.apply(outline, com.retromod.core.ClassResourceInspector::readWithCode)) {
            return classBytes;
        }
        // Only handler annotations changed, so the full class is read again and given them.
        ClassNode classNode = new ClassNode();
        new ClassReader(classBytes).accept(classNode, 0);
        for (int i = 0; i < classNode.methods.size(); i++) {
            classNode.methods.get(i).visibleAnnotations = outline.methods.get(i).visibleAnnotations;
        }
        ClassWriter cw = new ClassWriter(0);
        classNode.accept(cw);
        return cw.toByteArray();
    }

    /** Disables a class mixin on targets that still lack a game member it shadows, after every repair has run. */
    public byte[] gateMissingShadows(byte[] classBytes) {
        // Drift repair and the ValueIO adapter may rename or drop shadows, so only what survives them is judged.
        if (classBytes == null || !has1215Refactor()) return classBytes;
        ClassNode outline = new ClassNode();
        new ClassReader(classBytes).accept(outline, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        if (!isMixinClass(outline) || !MixinShadowGate.apply(outline, transformer.getFuzzyResolver())) return classBytes;
        // Only the @Mixin annotation changed, so the full class is read again and given the new annotation.
        ClassNode classNode = new ClassNode();
        new ClassReader(classBytes).accept(classNode, 0);
        classNode.visibleAnnotations = outline.visibleAnnotations;
        classNode.invisibleAnnotations = outline.invisibleAnnotations;
        ClassWriter cw = new ClassWriter(0);
        classNode.accept(cw);
        return cw.toByteArray();
    }

    /** Drops the targets the host turned into an interface for a class mixin, or into a class for an interface mixin. */
    public byte[] declineTargetKindChanges(byte[] classBytes) {
        if (classBytes == null) return null;
        // Mixin stops the game on such a target even in a config that is not required, so the
        // target goes before any other repair spends work on it. Names are final here, after the remap.
        ClassNode outline = new ClassNode();
        new ClassReader(classBytes).accept(outline, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        if (!isMixinClass(outline)) return classBytes;
        ClassNode classNode = new ClassNode();
        new ClassReader(classBytes).accept(classNode, 0);
        if (!MixinTargetKindRepair.apply(classNode, this::hostTargetKind)) return classBytes;
        ClassWriter cw = new ClassWriter(0);
        classNode.accept(cw);
        return cw.toByteArray();
    }

    private MixinTargetKindRepair.Kind hostTargetKind(String target) {
        Boolean isInterface = transformer.targetKindIsInterface(target);
        if (isInterface == null) return MixinTargetKindRepair.Kind.UNKNOWN;
        return isInterface ? MixinTargetKindRepair.Kind.INTERFACE : MixinTargetKindRepair.Kind.CLASS;
    }

    /** Moves a Mixin's static initializer that builds an ItemStack to the first use of its fields. */
    public byte[] deferStaticItemStacks(byte[] classBytes) {
        // Mixin merges the initializer into the target's, and a 26.1 or newer host can load the
        // target before item components are bound, when building any stack throws.
        if (classBytes == null || !MixinLazyStaticInitializer.sourceBindsComponentsEarly(
                transformer.getModSourceVersion())) {
            return classBytes;
        }
        // A cheap structural read first, since this runs on every class of a Forge mod.
        ClassNode outline = new ClassNode();
        new ClassReader(classBytes).accept(outline,
                ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        if (!isMixinClass(outline)
                || outline.methods.stream().noneMatch(m -> m.name.equals("<clinit>"))) {
            return classBytes;
        }
        ClassNode classNode = new ClassNode();
        new ClassReader(classBytes).accept(classNode, 0);
        if (!MixinLazyStaticInitializer.handles(classNode)
                || !MixinLazyStaticInitializer.hostBindsComponentsLate(
                        com.retromod.core.RetromodVersion.TARGET_MC_VERSION, transformer.getFuzzyResolver())
                || !MixinLazyStaticInitializer.apply(classNode)) {
            return classBytes;
        }
        // The moved initializer keeps its stack maps and the added methods carry their own.
        ClassWriter cw = new ClassWriter(0);
        classNode.accept(cw);
        LOGGER.debug(RetromodLog.DETAIL, "Moved the static ItemStack setup of Mixin {} to its first use, "
                + "because this Minecraft version binds item components later", classNode.name);
        return cw.toByteArray();
    }

    /**
     * Points accessors for fields the host removed at runtime bridges. Their callers are pointed at
     * the same bridges by {@link MixinAccessorFieldMigration#rewriteCallSites}. The rules match Mojang
     * names, so this runs after the remap like the other descriptor-sensitive repairs.
     */
    public byte[] migrateRemovedFieldAccessors(byte[] classBytes) {
        String host = com.retromod.core.RetromodVersion.TARGET_MC_VERSION;
        if (classBytes == null || !MixinAccessorFieldMigration.appliesOn(host)) return classBytes;
        ClassNode classNode = new ClassNode();
        new ClassReader(classBytes).accept(classNode, 0);
        if (!isMixinClass(classNode)) return classBytes;
        List<MixinAccessorFieldMigration.FieldMigration> migrated = isInterfaceMixin(classNode)
                ? MixinAccessorFieldMigration.bridgeInterfaceMixinAccessors(classNode, host)
                : MixinAccessorFieldMigration.bridgeClassMixinAccessors(classNode, host);
        if (migrated.isEmpty()) return classBytes;
        // The mixin now calls the bridge itself, so the bridge travels with the mod.
        for (MixinAccessorFieldMigration.FieldMigration rule : migrated) {
            rule.bridgeClasses().forEach(bridge -> com.retromod.core.SyntheticEmbedder.registerClassResource(
                    transformer, bridge, RetromodTransformer.class));
        }
        ClassWriter cw = new ClassWriter(0);
        classNode.accept(cw);
        return cw.toByteArray();
    }

    /**
     * Rebuilds Mixin members whose old descriptor no longer resolves: a removed shadow becomes
     * mixin-owned state, and a member the host still offers under a different descriptor becomes
     * a mixin-owned bridge overload.
     *
     * <p>These repairs match Mojang descriptors, so they run after the main remap. A Fabric mod
     * still carries intermediary names when {@link #transformMixinClass} runs, so matching there
     * found nothing and left the mod to fail on the descriptor it was built against.
     */
    public byte[] applyLegacyMemberBridges(byte[] classBytes) {
        if (!has1215Refactor()) return classBytes;
        ClassNode classNode = new ClassNode();
        new ClassReader(classBytes).accept(classNode, 0);
        if (!isMixinClass(classNode)) return classBytes;

        boolean modified = MixinLegacyMemberBridge.apply(classNode);
        // A class mixin must extend a class in its target's hierarchy, where a generated base in the
        // mod jar is not unless the target is a mod class built on it.
        modified |= MixinGeneratedBaseRebase.apply(classNode, transformer::generatedLegacyBaseParent);
        modified |= MixinShadowRenames.apply(classNode, rename -> com.retromod.shim.common.LegacyMemberRenames
                .hostRenamed(rename, transformer.getFuzzyResolver()));
        modified |= MixinCommandParserBridge.apply(classNode, transformer.getFuzzyResolver());
        // 26.3 keeps the generator settings' surface rule in a holder under a new name. The repaired code
        // must link on the host, so the repair needs the indexed host jar.
        com.retromod.core.FuzzyMethodResolver host = transformer.getFuzzyResolver();
        MixinLinkCheck linkCheck = host != null && host.isIndexed() ? new MixinLinkCheck(host,
                transformer.getClassRedirectsForCurrentMod(), RetromodTransformer::readCurrentJarClassForAdapter,
                transformer.requiredLibraries()) : null;
        modified |= MixinMaterialRuleRepair.apply(classNode, linkCheck);
        // 26.3 resolves biomes through createResolver; an old head handler on the removed lookup moves onto it.
        modified |= MixinBiomeResolverRepair.apply(classNode);
        // On 26.3 a server's dimension tags are bound after its constructor, so worldgen setup hooked there moves later.
        modified |= MixinServerStartTiming.apply(classNode);
        if (MixinShadowFieldDemotion.handles(classNode.name)) {
            modified |= MixinShadowFieldDemotion.apply(classNode);
        }
        // Both prove the host member's new type from the indexed jar, so a Mixin built for the
        // host is left alone.
        modified |= MixinInvokerNarrowingRepair.apply(classNode, transformer.getFuzzyResolver());
        modified |= MixinContainerItemsAdapter.apply(classNode, transformer.getFuzzyResolver());
        if (!modified) return classBytes;

        // The repairs carry their own stack maps, so the class is written back as-is.
        ClassWriter cw = new ClassWriter(0);
        classNode.accept(cw);
        LOGGER.debug(RetromodLog.DETAIL, "Repaired legacy Mixin member(s) in {} for their current descriptors",
                classNode.name);
        return cw.toByteArray();
    }

    /** Points a Mixin at an absent placeholder so the framework skips it cleanly. */
    static boolean neutralizeMixin(ClassNode classNode) {
        AnnotationNode mixinAnn = null;
        for (List<AnnotationNode> anns : List.of(
                classNode.visibleAnnotations != null ? classNode.visibleAnnotations : List.<AnnotationNode>of(),
                classNode.invisibleAnnotations != null ? classNode.invisibleAnnotations : List.<AnnotationNode>of())) {
            for (AnnotationNode a : anns) {
                if (MIXIN_DESC.equals(a.desc)) { mixinAnn = a; break; }
            }
            if (mixinAnn != null) break;
        }
        if (mixinAnn == null) return false;

        if (mixinAnn.values == null) mixinAnn.values = new ArrayList<>();
        // Remove both supported forms of the original target list.
        for (int i = mixinAnn.values.size() - 2; i >= 0; i -= 2) {
            Object k = mixinAnn.values.get(i);
            if ("value".equals(k) || "targets".equals(k)) {
                mixinAnn.values.remove(i + 1);
                mixinAnn.values.remove(i);
            }
        }
        // The Retromod namespace makes an accidental real target very unlikely.
        String simple = classNode.name.substring(classNode.name.lastIndexOf('/') + 1);
        List<String> placeholder = new ArrayList<>();
        placeholder.add("retromod/stripped/" + simple);
        mixinAnn.values.add("targets");
        mixinAnn.values.add(placeholder);
        return true;
    }

    /** Whether the class carries a {@code @Mixin} annotation (visible or invisible). */
    private boolean isMixinClass(ClassNode classNode) {
        if (classNode.visibleAnnotations != null) {
            for (AnnotationNode annotation : classNode.visibleAnnotations) {
                if (MIXIN_DESC.equals(annotation.desc)) return true;
            }
        }
        if (classNode.invisibleAnnotations != null) {
            for (AnnotationNode annotation : classNode.invisibleAnnotations) {
                if (MIXIN_DESC.equals(annotation.desc)) return true;
            }
        }
        return false;
    }

    /** Whether the class is an interface mixin (@Accessor/@Invoker interfaces). */
    private boolean isInterfaceMixin(ClassNode classNode) {
        return (classNode.access & Opcodes.ACC_INTERFACE) != 0 && isMixinClass(classNode);
    }

    /**
     * Detect a mixin whose {@code @Mixin} target is a Minecraft class removed (not renamed)
     * on the host. Applying it makes the framework throw {@code ClassMetadataNotFoundException}
     * mid-transform and crash the game at bootstrap, often with a misleading vanilla-class
     * stacktrace that names no mod. #79: Spelunkery targets {@code LootDataManager}, deleted
     * in the 1.21 loot-data refactor.
     *
     * <p>Automatic complement to the curated {@link MixinBlocklist}; the mod loads with that
     * mixin inert. Fires only when:
     * <ul>
     *   <li>the target is a {@code net/minecraft/} class (mod/library targets resolve later
     *       via JiJ/companion mods);</li>
     *   <li>after resolving through class redirects + the intermediary map, the class still
     *       doesn't exist on the host ({@code initialize=false} probe, #14);</li>
     *   <li>MC is resolvable through the probe at all (else bail, don't strip everything).</li>
     * </ul>
     *
     * @return the removed target's internal name to neutralize, or {@code null} if every
     *         target resolves.
     */
    private String mixinTargetsRemovedClass(ClassNode classNode) {
        return mixinTargetsRemovedClass(classNode,
                com.retromod.core.EnvironmentDetector::hostClassExists);
    }

    /**
     * Testable core of {@link #mixinTargetsRemovedClass(ClassNode)}: the host-class probe
     * is injected so a unit test can simulate a runtime where a vanilla class is present or
     * absent (the test JVM has no Minecraft on its classpath).
     *
     * @param hostHasClass predicate: does this binary class name resolve on the host?
     */
    String mixinTargetsRemovedClass(ClassNode classNode, java.util.function.Predicate<String> hostHasClass) {
        AnnotationNode mixinAnn = null;
        for (List<AnnotationNode> anns : List.of(
                classNode.visibleAnnotations != null ? classNode.visibleAnnotations : List.<AnnotationNode>of(),
                classNode.invisibleAnnotations != null ? classNode.invisibleAnnotations : List.<AnnotationNode>of())) {
            for (AnnotationNode a : anns) {
                if (MIXIN_DESC.equals(a.desc)) { mixinAnn = a; break; }
            }
            if (mixinAnn != null) break;
        }
        if (mixinAnn == null || mixinAnn.values == null) return null;

        List<String> targets = new ArrayList<>();
        for (int i = 0; i + 1 < mixinAnn.values.size(); i += 2) {
            Object key = mixinAnn.values.get(i);
            Object val = mixinAnn.values.get(i + 1);
            if ("value".equals(key) && val instanceof List<?> classes) {
                // Class[] targets: each entry is an ASM Type
                for (Object t : classes) {
                    if (t instanceof Type type && type.getSort() == Type.OBJECT) {
                        targets.add(type.getInternalName());
                    }
                }
            } else if ("targets".equals(key) && val instanceof List<?> strings) {
                // String[] targets: '.'-separated fully-qualified names
                for (Object s : strings) {
                    if (s instanceof String str && !str.isEmpty()) {
                        targets.add(str.replace('.', '/'));
                    }
                }
            }
        }

        // Any vanilla class whose redirects reach a class Retromod rebuilds inside each mod: Minecraft's own code never
        // uses that copy, so a mixin on it changes nothing the mod expects. Decided by the redirect, so offline and at
        // run time alike, where Retromod's jar also answers for the copy.
        for (String target : targets) {
            if (target.startsWith("net/minecraft/") && reachesRebuiltClass(target) && !hostKeeps(target, hostHasClass)
                    && !movesToSplitRenderer(target, hostHasClass)) {
                return target;
            }
        }
        // A removed Forge overlay class Retromod rebuilt inside each mod: its mixin would land on the mod's own copy,
        // and the methods it injects into exist in no form on the host. Decided by the redirect, so offline too.
        String rebuiltForgeClass = com.retromod.shim.forge.LegacyGuiOverlayBridge.removedMixinTarget(
                targets, transformer::classRedirectForCurrentMod);
        if (rebuiltForgeClass != null) return rebuiltForgeClass;
        // The same for the removed item renderer base, which Minecraft 26.x draws no item through.
        String rebuiltRenderer = com.retromod.shim.common.LegacyItemRendererBridge.removedMixinTarget(
                targets, transformer::classRedirectForCurrentMod);
        if (rebuiltRenderer != null) return rebuiltRenderer;
        // And for ItemRenderer, which 26.1 removed and Retromod rebuilds inside each mod with only its old draw calls.
        String rebuiltItems = com.retromod.shim.common.LegacyItemDrawBridge.removedMixinTarget(
                targets, transformer::classRedirectForCurrentMod);
        if (rebuiltItems != null) return rebuiltItems;
        // And for the model shapers, BlockRenderDispatcher and old BakedModel, which the same bridge rebuilds or repoints.
        String rebuiltModels = com.retromod.shim.common.LegacyBakedItemBridge.removedMixinTarget(
                targets, transformer::classRedirectForCurrentMod);
        if (rebuiltModels != null) return rebuiltModels;
        // And for the old block and item color classes, which Retromod rebuilds inside each mod on Forge and NeoForge.
        String rebuiltColors = com.retromod.shim.common.LegacyColorClasses.removedMixinTarget(
                targets, transformer::classRedirectForCurrentMod);
        if (rebuiltColors != null) return rebuiltColors;
        // And for NeoForge's dynamic model types, which NeoForge 26.x removed and Retromod rebuilds inside each mod.
        String rebuiltNeoModels = com.retromod.shim.neoforge.LegacyNeoForgeBakedModelBridge.removedMixinTarget(
                targets, transformer::classRedirectForCurrentMod);
        if (rebuiltNeoModels != null) return rebuiltNeoModels;
        // And for ItemProperties, which 1.21.4 removed and Retromod rebuilds inside each mod without its old maps.
        String rebuiltProperties = com.retromod.shim.common.LegacyItemPropertiesBridge.removedMixinTarget(
                targets, transformer::classRedirectForCurrentMod);
        if (rebuiltProperties != null) return rebuiltProperties;

        // If MC itself isn't resolvable through the probe, every "absent" is a false
        // negative; don't strip. Keyed on a class present on every supported host (Blocks,
        // or its intermediary alias pre-26.1).
        if (!hostHasClass.test("net.minecraft.world.level.block.Blocks")
                && !hostHasClass.test("net.minecraft.class_2246")) {
            return null;
        }

        for (String target : targets) {
            if (!target.startsWith("net/minecraft/")) {
                continue; // only judge vanilla classes; mod/library targets resolve elsewhere
            }
            // Resolve through whatever Retromod would rewrite this to (a class redirect or
            // the intermediary->Mojang map); the host probe is the authority, redirects just
            // give the better name to ask.
            List<String> chain = redirectChain(target);
            boolean exists = false;
            for (String name : chain) {
                if (hostHasClass.test(name.replace('/', '.'))) {
                    exists = true;
                    break;
                }
            }
            if (!exists && !movesToSplitRenderer(target, hostHasClass)) {
                return target; // removed: neutralize this mixin
            }
        }
        return null;
    }

    /**
     * The target followed through every class redirect, starting with the target itself. An
     * intermediary name maps to its Mojang name, which a later version may move again (26.3's
     * {@code ItemInHandRenderer$HandRenderSelection}), so a single lookup judged a moved class as
     * removed. Any name in the chain that exists on the host keeps the mixin, as the single
     * lookup did, so following further can only keep more mixins, never strip one it kept.
     */
    private List<String> redirectChain(String target) {
        List<String> chain = new ArrayList<>();
        chain.add(target);
        String resolved = target;
        for (int hop = 0; hop < 8; hop++) {
            // A redirect limited to older mods stops the chain for a newer one, as in the bytecode pass.
            String next = transformer.classRedirectForCurrentMod(resolved);
            if (next.equals(resolved) || chain.contains(next)) break;
            chain.add(next);
            resolved = next;
        }
        return chain;
    }

    /**
     * The name a class ends up with after every class redirect, which is what the bytecode pass
     * reaches by repeating until nothing changes. A selector is annotation text that this class
     * rewrites once, so a single lookup left it on an intermediate name: an intermediary owner
     * mapped to {@code advancements/criterion/ConsumeItemTrigger} while 26.2 moved the class on to
     * {@code advancements/triggers/}, and the handler's own descriptor already named the new place.
     * After the first hop the chain stops short of a Retromod stand-in, because Minecraft's own
     * code, which the selector has to match, still names the host class.
     */
    private String finalRedirect(String internal) {
        List<String> chain = redirectChain(internal);
        if (chain.size() == 1) return internal;
        // A Minecraft class Retromod rebuilds inside each mod is never a mixin target or selector owner, even as the
        // first hop: Minecraft's code still names the removed class, so the old name is kept and the target check
        // declines it. Later hops already stop short of every Retromod class; loader API stand-ins keep their handling.
        if (internal.startsWith("net/minecraft/") && isRebuiltClass(chain.get(1))) return internal;
        String resolved = chain.get(1);
        for (int hop = 2; hop < chain.size() && !chain.get(hop).startsWith("com/retromod/"); hop++) {
            resolved = chain.get(hop);
        }
        return resolved;
    }

    /**
     * Whether the target, under any name its redirects pass through, is the old first-person renderer that the
     * post-remap adapter moves to 26.3's split renderer. On 26.3 its redirects end at Retromod's rebuilt copy, so the
     * last name alone hides it.
     */
    private boolean movesToSplitRenderer(String target, java.util.function.Predicate<String> hostHasClass) {
        for (String name : redirectChain(target)) {
            if (MixinFirstPersonRendererAdapter.movesAfterRemap(name, hostHasClass)) return true;
        }
        return false;
    }

    /** Whether the name is one of the classes Retromod rebuilds inside each mod that uses them. */
    private static boolean isRebuiltClass(String internal) {
        return internal.startsWith(com.retromod.shim.common.RebuiltApiClasses.ROOT);
    }

    /** Whether the host still has the class under one of its names before the rebuilt one, as when a redirect is only for older mods. */
    private boolean hostKeeps(String target, java.util.function.Predicate<String> hostHasClass) {
        for (String name : redirectChain(target)) {
            if (isRebuiltClass(name)) return false;
            if (hostHasClass.test(name.replace('/', '.'))) return true;
        }
        return false;
    }

    /** Whether a class's redirects, followed as the bytecode pass follows them, reach a class Retromod rebuilds. */
    private boolean reachesRebuiltClass(String target) {
        for (String name : redirectChain(target)) {
            if (isRebuiltClass(name)) return true;
        }
        return false;
    }

    /**
     * Whether a method carries an injector annotation: a SpongePowered injection
     * ({@code @Inject}/{@code @Redirect}/{@code @ModifyArg}/{@code @ModifyVariable}/...),
     * {@code @Overwrite}, or any MixinExtras annotation. Used by whole-class blocklist
     * entries to drop every handler while keeping constructors, {@code @Shadow}/
     * {@code @Accessor} members, and plain helpers.
     */
    private static boolean hasInjectorAnnotation(MethodNode m) {
        return injectorPresent(m.visibleAnnotations) || injectorPresent(m.invisibleAnnotations);
    }

    private static boolean injectorPresent(List<AnnotationNode> anns) {
        if (anns == null) return false;
        for (AnnotationNode a : anns) {
            if (a.desc == null) continue;
            if (a.desc.contains("spongepowered/asm/mixin/injection/")
                    || a.desc.contains("llamalad7/mixinextras/")
                    || OVERWRITE_DESC.equals(a.desc)) {
                return true;
            }
        }
        return false;
    }

    private int countParameterSlots(String desc) {
        int slots = 0;
        int i = 1; // skip '('
        while (i < desc.length() && desc.charAt(i) != ')') {
            char c = desc.charAt(i);
            if (c == 'D' || c == 'J') {
                slots += 2;
                i++;
            } else if (c == 'L') {
                slots++;
                int end = desc.indexOf(';', i);
                if (end < 0) break; // malformed (no ';'): indexOf+1 would reset i and spin forever
                i = end + 1;
            } else if (c == '[') {
                i++;
                while (i < desc.length() && desc.charAt(i) == '[') i++; // array dimensions
                if (i < desc.length() && desc.charAt(i) == 'L') {
                    int end = desc.indexOf(';', i);
                    if (end < 0) break; // malformed
                    i = end + 1;
                } else {
                    i++; // primitive array
                }
                slots++;
            } else {
                slots++;
                i++;
            }
        }
        return slots;
    }

    /**
     * Transform @Mixin annotation targets.
     */
    private boolean transformMixinAnnotation(AnnotationNode annotation, String mixinName) {
        boolean modified = false;

        if (annotation.values == null) return false;

        for (int i = 0; i < annotation.values.size(); i += 2) {
            String key = (String) annotation.values.get(i);
            Object value = annotation.values.get(i + 1);

            if ("targets".equals(key) && value instanceof List<?> targets) {
                // string targets: @Mixin(targets = {"net.minecraft.class_310"})
                List<String> newTargets = new ArrayList<>();
                for (Object target : targets) {
                    if (target instanceof String s) {
                        // A class the Minecraft rename table renamed was reworked too, so a mixin on it stays inert.
                        boolean kept = transformer.isMojangClassRename(s.replace('.', '/'));
                        if (kept) logKeptInert(mixinName, s);
                        String redirected = kept ? s : redirectClassName(s);
                        newTargets.add(redirected);
                        currentTargetOwners.get().add(redirected.replace('.', '/'));
                        if (!s.equals(redirected)) {
                            modified = true;
                            LOGGER.debug("Redirected Mixin target: {} -> {}", s, redirected);
                        }
                    } else {
                        newTargets.add(target.toString());
                    }
                }
                annotation.values.set(i + 1, newTargets);
            } else if ("value".equals(key) && value instanceof List<?> values) {
                // type targets: @Mixin(value = {class_310.class}); ASM stores them as Type
                List<Object> newValues = new ArrayList<>();
                for (Object v : values) {
                    if (v instanceof org.objectweb.asm.Type type) {
                        String internal = type.getInternalName();
                        boolean kept = transformer.isMojangClassRename(internal);
                        if (kept) logKeptInert(mixinName, internal);
                        String redirected = kept ? internal : finalRedirect(internal);
                        currentTargetOwners.get().add(redirected);
                        if (!internal.equals(redirected)) {
                            newValues.add(org.objectweb.asm.Type.getObjectType(redirected));
                            modified = true;
                            LOGGER.debug("Redirected Mixin value target: {} -> {}", internal, redirected);
                        } else {
                            newValues.add(v);
                        }
                    } else {
                        newValues.add(v);
                    }
                }
                annotation.values.set(i + 1, newValues);
            }
        }

        return modified;
    }
    
    private static void logKeptInert(String mixinName, String target) {
        LOGGER.debug(RetromodLog.DETAIL, "Left Mixin {} on {}: this host renamed and reworked that class, "
                + "so the Mixin does not apply, as before", mixinName, target);
    }

    /**
     * Transform method annotations (@Inject, @Redirect, etc).
     */
    private boolean transformMethodAnnotations(MethodNode method) {
        boolean modified = false;

        // mixin annotations can be visible or invisible
        for (List<AnnotationNode> annotations : List.of(
                method.visibleAnnotations != null ? method.visibleAnnotations : List.<AnnotationNode>of(),
                method.invisibleAnnotations != null ? method.invisibleAnnotations : List.<AnnotationNode>of())) {
            for (AnnotationNode annotation : annotations) {
                String desc = annotation.desc;

                if (desc != null && desc.startsWith("Lorg/spongepowered/asm/mixin/injection/")
                        && !desc.contains("/callback/")) {
                    // Family-prefix dispatch, mirroring the MixinExtras branch below. The former
                    // explicit whitelist silently skipped @ModifyArgs (plural) and
                    // @ModifyConstant, leaving their selectors unremapped (#157, nekomasfixed's
                    // LabelCommandRendererCommandMixin + the wildfire
                    // NetherFortressGeneratorMixin). Non-selector members of the package
                    // (@Surrogate/@Group/@Coerce) pass through untouched: the walker only
                    // rewrites method/at/target/slice keys and adds nothing unless it rewrote
                    // something.
                    modified |= transformInjectionAnnotation(annotation, false);
                } else if (desc != null && desc.startsWith(MIXINEXTRAS_INJECTOR_PREFIX)) {
                    // MixinExtras injectors (@WrapOperation, @ModifyExpressionValue,
                    // @ModifyReturnValue, ...) carry the same method=/at=/target= selectors as
                    // core injectors but were never dispatched, so a renamed target failed with
                    // "Scanned 0 target(s)" (#50 Revamped Phantoms). Same remap; require=0 is
                    // added only when a selector was actually rewritten, so an untouched
                    // MixinExtras mixin stays byte-identical.
                    modified |= transformInjectionAnnotation(annotation, true);
                } else if (SHADOW_DESC.equals(desc) || OVERWRITE_DESC.equals(desc)) {
                    modified |= transformShadowAnnotation(annotation, method);
                } else if (ACCESSOR_DESC.equals(desc) || INVOKER_DESC.equals(desc)) {
                    modified |= transformAccessorAnnotation(annotation, method);
                } else if (EXPRESSION_DEFINITIONS_DESC.equals(desc)
                        || EXPRESSION_DEFINITION_DESC.equals(desc)) {
                    modified |= transformExpressionDefinitions(annotation);
                }
            }
        }

        return modified;
    }

    private static final String EXPRESSION_DEFINITION_DESC =
            "Lcom/llamalad7/mixinextras/expression/Definition;";
    private static final String EXPRESSION_DEFINITIONS_DESC =
            "Lcom/llamalad7/mixinextras/expression/Definitions;";

    /**
     * Remaps the member selectors of MixinExtras expression {@code @Definition}s. An expression
     * injector names its target call or field there, not in {@code @At}, so a stale
     * {@code method = "Lclass_1309;method_6032()F"} leaves the expression unmatched. These
     * injectors usually carry {@code require = 0}, so the mod's feature disappears without an
     * error (Minepathy's poison mixin).
     */
    private boolean transformExpressionDefinitions(AnnotationNode annotation) {
        if (annotation.values == null) return false;
        if (EXPRESSION_DEFINITIONS_DESC.equals(annotation.desc)) {
            boolean modified = false;
            for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
                if ("value".equals(annotation.values.get(i))
                        && annotation.values.get(i + 1) instanceof List<?> definitions) {
                    for (Object definition : definitions) {
                        if (definition instanceof AnnotationNode node) {
                            modified |= transformExpressionDefinitions(node);
                        }
                    }
                }
            }
            return modified;
        }
        boolean modified = false;
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            Object key = annotation.values.get(i);
            if (!("method".equals(key) || "field".equals(key))
                    || !(annotation.values.get(i + 1) instanceof List<?> selectors)) {
                continue;
            }
            List<Object> remapped = new ArrayList<>(selectors.size());
            boolean changed = false;
            for (Object selector : selectors) {
                if (selector instanceof String s) {
                    String redirected = redirectMethodTarget(s);
                    changed |= !s.equals(redirected);
                    remapped.add(redirected);
                } else {
                    remapped.add(selector);
                }
            }
            if (changed) {
                annotation.values.set(i + 1, remapped);
                modified = true;
            }
        }
        return modified;
    }
    
    /**
     * Transform @Inject, @Redirect, @ModifyArg, @ModifyVariable annotations.
     */
    private boolean transformInjectionAnnotation(AnnotationNode annotation, boolean mixinExtras) {
        boolean modified = false;

        if (annotation.values == null) {
            annotation.values = new ArrayList<>();
        }

        boolean hasRequire = false;
        int explicitRequireIndex = -1;

        for (int i = 0; i < annotation.values.size(); i += 2) {
            String key = (String) annotation.values.get(i);
            Object value = annotation.values.get(i + 1);

            if ("require".equals(key)) {
                hasRequire = true;
                if (value instanceof Integer count && count > 0) explicitRequireIndex = i + 1;
            }

            if ("method".equals(key)) {
                if (value instanceof List<?> methods) {
                    List<String> newMethods = new ArrayList<>();
                    for (Object m : methods) {
                        if (m instanceof String s) {
                            String redirected = redirectMethodTarget(s);
                            newMethods.add(redirected);
                            if (!s.equals(redirected)) {
                                modified = true;
                                LOGGER.debug("Redirected @Inject method: {} -> {}", s, redirected);
                            }
                        }
                    }
                    annotation.values.set(i + 1, newMethods);
                } else if (value instanceof String s) {
                    String redirected = redirectMethodTarget(s);
                    if (!s.equals(redirected)) {
                        annotation.values.set(i + 1, redirected);
                        modified = true;
                    }
                }
            }

            if ("at".equals(key)) {
                if (value instanceof AnnotationNode at) {
                    modified |= transformAtAnnotation(at);
                } else if (value instanceof List<?> ats) {
                    for (Object at : ats) {
                        if (at instanceof AnnotationNode atNode) {
                            modified |= transformAtAnnotation(atNode);
                        }
                    }
                }
            }

            // @Slice(from=@At(...), to=@At(...)) carries @At nodes the "at" branch never sees;
            // their target strings (often FIELD selectors) survived unremapped and made the whole
            // injection fail once everything else resolved (#157, nekomasfixed's BlocksMixin
            // slice-to Lclass_2246;field_46283:Lclass_2248;).
            if ("slice".equals(key)) {
                List<Object> slices = value instanceof List<?> l
                        ? new ArrayList<>(l)
                        : List.of(value);
                for (Object sl : slices) {
                    if (!(sl instanceof AnnotationNode sliceNode) || sliceNode.values == null) {
                        continue;
                    }
                    for (int j = 0; j < sliceNode.values.size(); j += 2) {
                        String sk = (String) sliceNode.values.get(j);
                        if (("from".equals(sk) || "to".equals(sk))
                                && sliceNode.values.get(j + 1) instanceof AnnotationNode sliceAt) {
                            modified |= transformAtAnnotation(sliceAt);
                        }
                    }
                }
            }

            // "target" appears on MixinExtras annotations (@ModifyExpressionValue) and some
            // @Inject variants, same shape as @At's target. Left stale, the processor refuses
            // the injection with "specifies a target class 'X', which is not supported"
            // (CustomHUD 4.1.3 on 26.1.2).
            if ("target".equals(key)) {
                if (value instanceof List<?> targets) {
                    List<String> newTargets = new ArrayList<>();
                    boolean changed = false;
                    for (Object t : targets) {
                        if (t instanceof String s) {
                            String redirected = redirectMethodTarget(s);
                            newTargets.add(redirected);
                            if (!s.equals(redirected)) {
                                changed = true;
                                LOGGER.debug("Redirected @ModifyExpressionValue/@Inject target: {} -> {}", s, redirected);
                            }
                        } else {
                            // non-string entry: leave the original list alone
                            newTargets = null;
                            break;
                        }
                    }
                    if (newTargets != null && changed) {
                        annotation.values.set(i + 1, newTargets);
                        modified = true;
                    }
                } else if (value instanceof String s) {
                    String redirected = redirectMethodTarget(s);
                    if (!s.equals(redirected)) {
                        annotation.values.set(i + 1, redirected);
                        modified = true;
                        LOGGER.debug("Redirected @ModifyExpressionValue/@Inject target: {} -> {}", s, redirected);
                    }
                }
            }

            // Downgrade CAPTURE_FAILHARD to CAPTURE_FAILSOFT. FAILHARD is a fatal
            // BootstrapMethodError at MC load when the injection site's locals don't match
            // the mixin's expected shape, which happens whenever MC changes locals across
            // versions (architectury MixinFallingBlockEntity, after FallingBlockEntity.tick()
            // gained a ServerLevel local on 26.1). FAILSOFT skips the injection with a
            // warning instead, so only that feature dies and MC still boots. Enum values are
            // stored as a String[]: [0] descriptor, [1] constant name.
            if ("locals".equals(key) && value instanceof String[] enumValue
                    && enumValue.length == 2
                    && "Lorg/spongepowered/asm/mixin/injection/callback/LocalCapture;".equals(enumValue[0])
                    && "CAPTURE_FAILHARD".equals(enumValue[1])) {
                // Allocate a new String[]: ASM can share the array across AnnotationNode
                // instances when classnodes are reused, and an in-place edit would hide the
                // CAPTURE_FAILHARD from a later pass.
                annotation.values.set(i + 1, new String[]{enumValue[0], "CAPTURE_FAILSOFT"});
                modified = true;
                LOGGER.debug("Downgraded CAPTURE_FAILHARD to CAPTURE_FAILSOFT in mixin annotation");
            }
        }

        // require=0 soft-fails an injection whose target no longer exists. Core injectors get
        // it unconditionally; MixinExtras injectors only when a selector was rewritten above,
        // so a mixin we did not touch stays byte-identical.
        if (!hasRequire && (!mixinExtras || modified)) {
            annotation.values.add("require");
            annotation.values.add(0);
            modified = true;
        }
        // An explicit require=1 asserts a match against the mod's original Minecraft version.
        // On a newer host a missed constant or call site then aborts Mixin with a fatal
        // InjectionError, which the non-fatal config cannot override.
        if (explicitRequireIndex >= 0 && (!mixinExtras || modified)) {
            annotation.values.set(explicitRequireIndex, 0);
            modified = true;
        }

        return modified;
    }
    
    /**
     * Transform @At annotation targets.
     */
    private boolean transformAtAnnotation(AnnotationNode annotation) {
        boolean modified = false;
        
        if (annotation.values == null) return false;
        
        for (int i = 0; i < annotation.values.size(); i += 2) {
            String key = (String) annotation.values.get(i);
            Object value = annotation.values.get(i + 1);
            
            // "target" is the method/field reference
            if ("target".equals(key) && value instanceof String s) {
                String redirected = redirectMethodTarget(s);
                if (!s.equals(redirected)) {
                    annotation.values.set(i + 1, redirected);
                    modified = true;
                    LOGGER.debug("Redirected @At target: {} -> {}", s, redirected);
                }
            }
        }
        
        return modified;
    }
    
    /**
     * Transform @Shadow and @Overwrite annotations.
     */
    private boolean transformShadowAnnotation(AnnotationNode annotation, MethodNode method) {
        // for @Shadow the method name itself is the target
        String oldName = method.name;
        String newName = remapMethodName(oldName, method.desc);

        if (!newName.equals(oldName)) {
            method.name = newName;
            LOGGER.debug("Renamed @Shadow method: {} -> {}", oldName, newName);
            return true;
        }

        return false;
    }
    
    /**
     * Transform @Accessor and @Invoker annotations.
     */
    private boolean transformAccessorAnnotation(AnnotationNode annotation, MethodNode method) {
        boolean modified = false;
        boolean isInvoker = INVOKER_DESC.equals(annotation.desc);
        String accessorFieldDesc = isInvoker ? null : accessorFieldDescriptor(method);

        boolean hasExplicitValue = false;
        if (annotation.values != null) {
            for (int i = 0; i < annotation.values.size(); i += 2) {
                String key = (String) annotation.values.get(i);
                Object value = annotation.values.get(i + 1);

                if ("value".equals(key) && value instanceof String s) {
                    hasExplicitValue = true;
                    String redirected = remapMethodName(s, isInvoker ? method.desc : null);
                    if (!isInvoker && redirected.equals(s)) {
                        redirected = remapFieldName(s, accessorFieldDesc);
                    }
                    if (isInvoker && redirected.equals(s)) {
                        redirected = renamedInvokerTarget(s, method.desc);
                    }
                    if (!s.equals(redirected)) {
                        annotation.values.set(i + 1, redirected);
                        modified = true;
                        LOGGER.debug("Redirected @Accessor/Invoker: {} -> {}", s, redirected);
                    }
                }
            }
        }

        // no explicit value: derive the target from the method name
        if (!hasExplicitValue) {
            String methodName = method.name;
            String target = null;

            if (isInvoker && methodName.startsWith("invoke")) {
                // invokeFindSlot -> findSlot
                target = Character.toLowerCase(methodName.charAt(6)) + methodName.substring(7);
            } else if (!isInvoker) {
                target = inferredAccessorFieldName(method);
            }

            if (target != null) {
                String redirected = isInvoker
                        ? remapMethodName(target, method.desc)
                        : remapFieldName(target, accessorFieldDesc);
                if (isInvoker && redirected.equals(target)) {
                    redirected = renamedInvokerTarget(target, method.desc);
                }
                if (!redirected.equals(target)) {
                    if (annotation.values == null) {
                        annotation.values = new ArrayList<>();
                    }
                    annotation.values.add("value");
                    annotation.values.add(redirected);
                    modified = true;
                    LOGGER.debug("Added @{} value: {} -> {} (from method {})",
                            isInvoker ? "Invoker" : "Accessor", target, redirected, methodName);
                }
            }
        }

        return modified;
    }

    /** An invoker's target on a single-target mixin, renamed when the host renamed that method. */
    private String renamedInvokerTarget(String name, String descriptor) {
        Set<String> targetOwners = currentTargetOwners.get();
        if (targetOwners.size() != 1) return name;
        // An invoker has its target's descriptor, after the class redirects.
        String renamed = transformer.mojangSelectorRename(
                targetOwners.iterator().next(), name, remapDescriptorClasses(descriptor));
        return renamed != null ? renamed : name;
    }

    private static String accessorFieldDescriptor(MethodNode method) {
        org.objectweb.asm.Type[] args = org.objectweb.asm.Type.getArgumentTypes(method.desc);
        org.objectweb.asm.Type result = org.objectweb.asm.Type.getReturnType(method.desc);
        if (args.length == 0 && result.getSort() != org.objectweb.asm.Type.VOID) {
            return result.getDescriptor();
        }
        if (args.length == 1 && result.getSort() == org.objectweb.asm.Type.VOID) {
            return args[0].getDescriptor();
        }
        return null;
    }

    /** Moves a single-target accessor mixin when its registered field moved to another owner. */
    private boolean transformAccessorOwnerMove(ClassNode classNode) {
        if ((classNode.access & Opcodes.ACC_INTERFACE) == 0
                || !classNode.fields.isEmpty()
                || !classNode.interfaces.isEmpty()
                || classNode.methods.isEmpty()) {
            return false;
        }

        AnnotationNode mixin = findMixinAnnotation(classNode);
        String owner = singleMixinTarget(mixin);
        if (owner == null) return false;

        List<AnnotationNode> accessors = new ArrayList<>();
        List<MethodNode> accessorMethods = new ArrayList<>();
        RetromodTransformer.FieldTarget move = null;
        for (MethodNode method : classNode.methods) {
            AnnotationNode accessor = singleMethodAnnotation(method, ACCESSOR_DESC);
            if (accessor == null || hasUnsafeMixinMethodAnnotation(method)) return false;

            String fieldName = annotationString(accessor, "value");
            if (fieldName == null || fieldName.isEmpty()) {
                fieldName = inferredAccessorFieldName(method);
            }
            String fieldDesc = accessorFieldDescriptor(method);
            if (fieldName == null || fieldDesc == null) return false;

            RetromodTransformer.FieldTarget candidate = transformer.getFieldRedirects().get(
                    new RetromodTransformer.FieldKey(owner, fieldName));
            if (candidate == null
                    || candidate.owner().equals(owner)
                    || !fieldDesc.equals(candidate.oldDesc())
                    || !fieldDesc.equals(candidate.newDesc())) {
                return false;
            }
            if (move != null && !move.equals(candidate)) return false;

            move = candidate;
            accessors.add(accessor);
            accessorMethods.add(method);
        }
        if (move == null) return false;

        replaceMixinTarget(mixin, move.owner());
        for (int i = 0; i < accessors.size(); i++) {
            AnnotationNode accessor = accessors.get(i);
            setAnnotationValue(accessor, "value", move.name());
            setAnnotationValue(accessor, "remap", false);
            MethodNode method = accessorMethods.get(i);
            if (isAccessorSetter(method)
                    && transformer.isMutableAccessorDestination(
                        move.owner(), move.name(), move.newDesc())) {
                addVisibleAnnotation(method, MUTABLE_DESC);
            }
        }
        LOGGER.debug(RetromodLog.DETAIL, "Moved accessor mixin {} target {} -> {} for field {}",
                classNode.name, owner, move.owner(), move.name());
        return true;
    }

    private static AnnotationNode singleMethodAnnotation(MethodNode method, String descriptor) {
        AnnotationNode found = null;
        for (List<AnnotationNode> annotations : List.of(
                method.visibleAnnotations != null ? method.visibleAnnotations : List.<AnnotationNode>of(),
                method.invisibleAnnotations != null ? method.invisibleAnnotations : List.<AnnotationNode>of())) {
            for (AnnotationNode annotation : annotations) {
                if (!descriptor.equals(annotation.desc)) continue;
                if (found != null) return null;
                found = annotation;
            }
        }
        return found;
    }

    private static boolean hasUnsafeMixinMethodAnnotation(MethodNode method) {
        for (List<AnnotationNode> annotations : List.of(
                method.visibleAnnotations != null ? method.visibleAnnotations : List.<AnnotationNode>of(),
                method.invisibleAnnotations != null ? method.invisibleAnnotations : List.<AnnotationNode>of())) {
            for (AnnotationNode annotation : annotations) {
                if ((annotation.desc.startsWith("Lorg/spongepowered/asm/mixin/")
                        && !ACCESSOR_DESC.equals(annotation.desc)
                        && !MUTABLE_DESC.equals(annotation.desc))
                        || annotation.desc.startsWith(MIXINEXTRAS_INJECTOR_PREFIX)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String inferredAccessorFieldName(MethodNode method) {
        Matcher matcher = ACCESSOR_NAME_PATTERN.matcher(method.name);
        if (!matcher.matches()) return null;

        String prefix = matcher.group(1);
        if (isAccessorSetter(method) ? !"set".equals(prefix)
                : accessorFieldDescriptor(method) == null || "set".equals(prefix)) {
            return null;
        }

        String namePart = matcher.group(2);
        String firstCharacter = matcher.group(3);
        String remainder = matcher.group(4);
        boolean allUpperCase = namePart.toUpperCase(Locale.ROOT).equals(namePart);
        return (allUpperCase ? firstCharacter : firstCharacter.toLowerCase(Locale.ROOT))
                + remainder;
    }

    private static boolean isAccessorSetter(MethodNode method) {
        return org.objectweb.asm.Type.getArgumentTypes(method.desc).length == 1
                && org.objectweb.asm.Type.getReturnType(method.desc).getSort()
                    == org.objectweb.asm.Type.VOID;
    }

    private static void addVisibleAnnotation(MethodNode method, String descriptor) {
        for (List<AnnotationNode> annotations : List.of(
                method.visibleAnnotations != null
                        ? method.visibleAnnotations : List.<AnnotationNode>of(),
                method.invisibleAnnotations != null
                        ? method.invisibleAnnotations : List.<AnnotationNode>of())) {
            if (annotations.stream().anyMatch(a -> descriptor.equals(a.desc))) {
                return;
            }
        }
        if (method.visibleAnnotations == null) {
            method.visibleAnnotations = new ArrayList<>();
        }
        method.visibleAnnotations.add(new AnnotationNode(descriptor));
    }

    private static AnnotationNode findMixinAnnotation(ClassNode classNode) {
        for (List<AnnotationNode> annotations : List.of(
                classNode.visibleAnnotations != null ? classNode.visibleAnnotations : List.<AnnotationNode>of(),
                classNode.invisibleAnnotations != null ? classNode.invisibleAnnotations : List.<AnnotationNode>of())) {
            for (AnnotationNode annotation : annotations) {
                if (MIXIN_DESC.equals(annotation.desc)) return annotation;
            }
        }
        return null;
    }

    private static String singleMixinTarget(AnnotationNode mixin) {
        if (mixin == null || mixin.values == null) return null;
        List<String> declaredTargets = new ArrayList<>();
        for (int i = 0; i < mixin.values.size(); i += 2) {
            Object key = mixin.values.get(i);
            if (!"value".equals(key) && !"targets".equals(key)) continue;
            Object value = mixin.values.get(i + 1);
            if (!(value instanceof List<?> targets)) return null;
            for (Object target : targets) {
                if (target instanceof org.objectweb.asm.Type type) {
                    declaredTargets.add(type.getInternalName());
                } else if (target instanceof String name) {
                    declaredTargets.add(name.replace('.', '/'));
                } else {
                    return null;
                }
            }
        }
        return declaredTargets.size() == 1 ? declaredTargets.get(0) : null;
    }

    private static void replaceMixinTarget(AnnotationNode mixin, String newOwner) {
        for (int i = 0; i < mixin.values.size(); i += 2) {
            Object key = mixin.values.get(i);
            if (!"value".equals(key) && !"targets".equals(key)) continue;
            Object value = mixin.values.get(i + 1);
            if (!(value instanceof List<?> targets) || targets.size() != 1) continue;
            Object old = targets.get(0);
            if (old instanceof org.objectweb.asm.Type) {
                mixin.values.set(i + 1, new ArrayList<>(List.of(
                        org.objectweb.asm.Type.getObjectType(newOwner))));
            } else if (old instanceof String name) {
                String replacement = name.contains(".") ? newOwner.replace('/', '.') : newOwner;
                mixin.values.set(i + 1, new ArrayList<>(List.of(replacement)));
            }
            return;
        }
    }

    private static String annotationString(AnnotationNode annotation, String key) {
        if (annotation.values == null) return null;
        for (int i = 0; i < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i)) && annotation.values.get(i + 1) instanceof String s) {
                return s;
            }
        }
        return null;
    }

    private static void setAnnotationValue(AnnotationNode annotation, String key, Object value) {
        if (annotation.values == null) annotation.values = new ArrayList<>();
        for (int i = 0; i < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i))) {
                annotation.values.set(i + 1, value);
                return;
            }
        }
        annotation.values.add(key);
        annotation.values.add(value);
    }
    
    /**
     * Transform field annotations.
     */
    private boolean transformFieldAnnotations(FieldNode field) {
        boolean modified = false;
        for (List<AnnotationNode> annotations : List.of(
                field.visibleAnnotations != null ? field.visibleAnnotations : List.<AnnotationNode>of(),
                field.invisibleAnnotations != null ? field.invisibleAnnotations : List.<AnnotationNode>of())) {
            for (AnnotationNode annotation : annotations) {
                if (SHADOW_DESC.equals(annotation.desc)) {
                    String oldName = field.name;
                    String newName = remapFieldName(oldName, field.desc);
                    if (!newName.equals(oldName)) {
                        field.name = newName;
                        LOGGER.debug("Renamed @Shadow field: {} -> {}", oldName, newName);
                        modified = true;
                    }
                }
            }
        }
        return modified;
    }

    /** A renamed shadow is still referenced through the mixin class until Mixin merges it. */
    private static void rewriteShadowFieldReferences(
            ClassNode classNode, List<ShadowFieldRename> renames) {
        for (MethodNode method : classNode.methods) {
            for (org.objectweb.asm.tree.AbstractInsnNode insn = method.instructions.getFirst();
                    insn != null; insn = insn.getNext()) {
                if (!(insn instanceof org.objectweb.asm.tree.FieldInsnNode fieldInsn)
                        || !classNode.name.equals(fieldInsn.owner)) {
                    continue;
                }
                for (ShadowFieldRename rename : renames) {
                    if (rename.oldName().equals(fieldInsn.name)
                            && rename.descriptor().equals(fieldInsn.desc)) {
                        fieldInsn.name = rename.newName();
                        break;
                    }
                }
            }
        }
    }

    private record ShadowFieldRename(String oldName, String newName, String descriptor) {}
    
    /**
     * Redirect a class name if needed.
     */
    private String redirectClassName(String className) {
        String internal = className.replace('.', '/');
        String redirected = finalRedirect(internal);
        // preserve the input's separator style
        return className.contains(".") ? redirected.replace('/', '.') : redirected;
    }
    
    /**
     * Redirect a method target reference.
     * Handles various Mixin target formats:
     * - "methodName" (simple)
     * - "methodName(Largs;)Lreturn;" (with descriptor)
     * - "Lowner;methodName(Largs;)Lreturn;" (full reference)
     */
    private String redirectMethodTarget(String target) {
        String direct = tables().methodTargetRedirects().get(target);
        if (direct != null) {
            return remapDescriptorClasses(direct);
        }
        // A selector that names a class the mod keeps is its refmap key, so none of its other class names may move.
        java.util.function.UnaryOperator<String> selectorClass =
                namesKeptDevClass(target) ? this::refmapKeyClass : this::finalRedirect;

        // owner-qualified form: [Lowner;]methodName[(descriptor)] or the FIELD form
        // [Lowner;]fieldName:Ltype; (a @At(value="FIELD") / @Redirect field target)
        if (target.startsWith("L") && target.contains(";")) {
            int semiIdx = target.indexOf(';');
            String owner = target.substring(1, semiIdx);
            String rest = target.substring(semiIdx + 1);

            String newOwner = selectorClass.apply(owner);

            int descIdx = rest.indexOf('(');
            // FIELD selector: "fieldName:Ltype;" (a ':' with no method descriptor). This was
            // previously parsed as a METHOD name, so the whole "field_46283:Lnet/minecraft/
            // class_2248;" tail survived unmapped while the method selector in the same mixin
            // was rewritten (#157, nekomasfixed's BlocksMixin).
            int colonIdx = rest.indexOf(':');
            if (descIdx < 0 && colonIdx >= 0) {
                String fieldName = rest.substring(0, colonIdx);
                String fieldDesc = remapDescriptorClasses(rest.substring(colonIdx + 1), selectorClass);
                String newField = transformer.remapQualifiedFieldName(
                        newOwner, fieldName, fieldDesc);
                return "L" + newOwner + ";" + newField + ":" + fieldDesc;
            }
            String methodName = descIdx >= 0 ? rest.substring(0, descIdx) : rest;
            String desc = descIdx >= 0 ? rest.substring(descIdx) : "";

            desc = remapDescriptorClasses(desc, selectorClass);
            String newMethod = transformer.remapQualifiedMethodName(
                    newOwner, remapMethodName(methodName, desc), desc);

            return "L" + newOwner + ";" + newMethod + desc;
        }

        // Forge refmaps store accessor, invoker, and shadow targets without an owner, and no
        // mixin target is in scope while a refmap is read (#269, Wither Storm's f_20888_).
        int descIdx = target.indexOf('(');
        int colonIdx = target.indexOf(':');
        if (descIdx < 0 && colonIdx > 0) {
            String fieldName = target.substring(0, colonIdx);
            String fieldDesc = remapDescriptorClasses(target.substring(colonIdx + 1));
            String newField = remapFieldName(fieldName, fieldDesc);
            if (newField.equals(fieldName)) {
                newField = transformer.remapOwnerlessSrgName(fieldName, true);
            }
            return newField + ":" + fieldDesc;
        }

        // name with descriptor, no owner
        if (descIdx >= 0) {
            String methodName = target.substring(0, descIdx);
            String desc = target.substring(descIdx);

            // never rename constructors/static initializers
            desc = remapDescriptorClasses(desc, selectorClass);
            String newMethod = methodName.startsWith("<")
                ? methodName
                : remapOwnerlessMethodName(methodName, desc);
            return newMethod + desc;
        }

        // bare name (never rename constructors)
        if (target.startsWith("<")) return target;
        return remapOwnerlessMethodName(target, "");
    }

    private String remapOwnerlessMethodName(String name, String descriptor) {
        String renamed = remapBareMethodName(name, descriptor);
        return renamed.equals(name) ? transformer.remapOwnerlessSrgName(name, false) : renamed;
    }

    /** Remap an owner-qualified selector stored in a refmap resource. */
    public String remapResourceSelector(String target) {
        return remapResourceSelectorWithRepair(target).selector();
    }

    /** A resource selector after redirects, with an optional exact host-signature repair. */
    public record ResourceSelectorResult(String selector,
            AutomaticMixinTranslator.ResourceSelectorRepair repair) {}

    /** Remaps one refmap value while retaining the proof needed for its handler class. */
    public ResourceSelectorResult remapResourceSelectorWithRepair(String target) {
        String remapped = redirectMethodTarget(target);
        AutomaticMixinTranslator automatic =
                new AutomaticMixinTranslator(transformer.getFuzzyResolver());
        // A target the host renamed resolves under its new name when its descriptor stayed, or when
        // the parameter repair, which retypes the handler with it, proves the new one. Any other
        // descriptor waits for the refmap repair after the class pass, which checks the handler.
        String renamed = MixinSelectorRenames.renameResourceSelector(transformer.getFuzzyResolver(), remapped);
        AutomaticMixinTranslator.ResourceSelectorRepair repair = renamed.equals(remapped)
                ? automatic.planResourceSelector(remapped).orElse(null)
                : automatic.planResourceSelector(renamed).orElse(null);
        if (repair == null && !renamed.equals(remapped)
                && transformer.getFuzzyResolver().hasMethod(ownerOf(renamed), memberName(renamed), memberDesc(renamed))) {
            remapped = renamed;
        }
        return new ResourceSelectorResult(
                repair != null ? repair.replacement() : remapped, repair);
    }

    private static String ownerOf(String selector) {
        return selector.substring(1, selector.indexOf(';'));
    }

    private static String memberName(String selector) {
        return selector.substring(selector.indexOf(';') + 1, selector.indexOf('('));
    }

    private static String memberDesc(String selector) {
        return selector.substring(selector.indexOf('('));
    }

    /**
     * Remaps a selector without an owner. Ordinary redirects take priority; same-owner Mojang
     * renames are safe only when the mixin declares one target.
     */
    private String remapBareMethodName(String name) {
        return remapBareMethodName(name, "");
    }

    private String remapBareMethodName(String name, String descriptor) {
        String r = remapMethodName(name, descriptor);
        Set<String> targetOwners = currentTargetOwners.get();
        if (targetOwners.size() == 1 && !descriptor.isEmpty()) {
            String qualified = transformer.remapQualifiedMethodName(
                    targetOwners.iterator().next(), r, descriptor);
            if (!qualified.equals(r)) return qualified;
        }
        if (!r.equals(name)) return r;
        // A same-owner rename is keyed by name alone, so it stays off a selector that already names a method the host
        // declares (26.4 kept ChatComponent's private four-argument addMessage beside the renamed addMessage(Component)).
        if (hostDeclaresOnTarget(name, descriptor)) return name;
        return scopedRename(name).orElse(name);
    }

    /** Whether the mixin's single target on the indexed host itself declares the method a selector names. */
    private boolean hostDeclaresOnTarget(String name, String descriptor) {
        Set<String> targetOwners = currentTargetOwners.get();
        com.retromod.core.FuzzyMethodResolver host = transformer.getFuzzyResolver();
        if (targetOwners.size() != 1 || host == null || !host.isIndexed()) return false;
        // Mixin matches only methods the target declares, so an inherited one does not keep the name.
        List<com.retromod.core.FuzzyMethodResolver.MethodInfo> declared = host.getDeclaredMethods(targetOwners.iterator().next());
        if (!descriptor.isEmpty()) return declared.stream().anyMatch(m -> m.name().equals(name) && m.descriptor().equals(descriptor));
        // A bare selector names any overload, so only a mod whose names are the host's own may keep it.
        return builtForUnobfuscatedHost() && declared.stream().anyMatch(m -> m.name().equals(name));
    }

    /**
     * Finds a same-owner rename for a single-target mixin.
     */
    private Optional<String> scopedRename(String name) {
        Set<String> targetOwners = currentTargetOwners.get();
        if (targetOwners.size() != 1) {
            return Optional.empty();
        }
        String owner = targetOwners.iterator().next();
        Map<String, String> renames = tables().ownerScopedRenames().get(owner);
        String renamed = renames == null ? null : renames.get(name);
        if (AMBIGUOUS_RENAME.equals(renamed)) {
            return Optional.empty();
        }
        if (renamed == null && intermediaryNamesAreStale()) {
            // A name-only rename, such as 26.2's LevelRenderer.renderLevel to render, has no
            // descriptor-keyed redirect, so it reaches bare selectors only through this table.
            // Only on 26.1 and newer hosts, which resolve the selector by its Mojang name. On an
            // SRG or intermediary host the refmap is keyed by the old name, so a renamed selector
            // would miss its entry and name a method the runtime does not have.
            renamed = transformer.registeredMethodRename(owner, name);
        }
        // A Mojang-named mod's selector for a method its host renamed since the mod's version.
        if (renamed == null) renamed = transformer.mojangSelectorRename(owner, name, null);
        return Optional.ofNullable(renamed);
    }

    /**
     * Remap a method name using shim redirects first, then intermediary→Mojang mappings.
     */
    private String remapMethodName(String methodName, String descriptor) {
        String redirected = tables().methodTargetRedirects().get(methodName);
        if (redirected != null) return redirected;

        // The descriptor picks an id's old name where its current member changed shape.
        if (methodName.startsWith("method_") || methodName.startsWith("comp_")) {
            String mojang = transformer.intermediaryMemberName(methodName, descriptor, false);
            if (mojang != null) return mojang;
        }

        return methodName;
    }

    /**
     * Remap a field name using intermediary→Mojang mappings and shim field redirects.
     */
    private String remapFieldName(String fieldName) {
        return remapFieldName(fieldName, null);
    }

    private String remapFieldName(String fieldName, String descriptor) {
        // A bare @Shadow or @Accessor name belongs to the mixin target. Resolve it with that
        // owner so an unrelated field with the same short name cannot leak into the mixin.
        Set<String> targetOwners = currentTargetOwners.get();
        if (targetOwners.size() == 1) {
            String owner = targetOwners.iterator().next();
            return transformer.remapQualifiedFieldName(owner, fieldName, descriptor);
        }

        // Multiple-target mixins do not provide enough ownership information for a field
        // redirect, but an intermediary short name is still globally identifiable here. Record
        // component fields carry comp_ names instead of field_ ones.
        if (fieldName.startsWith("field_") || fieldName.startsWith("comp_")) {
            String mojang = transformer.intermediaryMemberName(fieldName, descriptor, true);
            if (mojang != null) return mojang;
        }
        return fieldName;
    }

    /** Whether a member selector names a class the mod keeps, so only its refmap entry, looked up as written, resolves it. */
    private boolean namesKeptDevClass(String selector) {
        int memberStart = 0;
        if (selector.startsWith("L") && selector.indexOf(';') > 0) {
            if (transformer.keepsDevNameInSelector(selector.substring(1, selector.indexOf(';')))) return true;
            memberStart = selector.indexOf(';') + 1;
        }
        // The descriptor follows the member name: every L in it starts a class name, which runs to its semicolon.
        int paren = selector.indexOf('(', memberStart);
        int colon = selector.indexOf(':', memberStart);
        int descriptor = paren < 0 ? colon : colon < 0 ? paren : Math.min(paren, colon);
        if (descriptor < 0) return false;
        for (int i = descriptor + 1; i < selector.length(); i++) {
            if (selector.charAt(i) != 'L') continue;
            int end = selector.indexOf(';', i);
            if (end < 0) return false;
            if (transformer.keepsDevNameInSelector(selector.substring(i + 1, end))) return true;
            i = end;
        }
        return false;
    }

    /** A class in a refmap key: an intermediary id moves, as the refmap pass moves it in the key, and any other name stays. */
    private String refmapKeyClass(String internal) {
        return internal.substring(internal.lastIndexOf('/') + 1).startsWith("class_") ? finalRedirect(internal) : internal;
    }

    /**
     * Remap intermediary class references within a descriptor string.
     * E.g. "(Lnet/minecraft/class_542;)V" → "(Lnet/minecraft/client/main/GameConfig;)V"
     */
    private String remapDescriptorClasses(String descriptor) {
        return remapDescriptorClasses(descriptor, this::finalRedirect);
    }

    private static String remapDescriptorClasses(String descriptor,
            java.util.function.UnaryOperator<String> redirect) {
        if (descriptor == null || descriptor.indexOf('L') < 0) return descriptor;

        StringBuilder result = new StringBuilder(descriptor.length());
        int i = 0;
        while (i < descriptor.length()) {
            if (descriptor.charAt(i) == 'L') {
                int semi = descriptor.indexOf(';', i);
                if (semi > 0) {
                    String className = descriptor.substring(i + 1, semi);
                    result.append('L').append(redirect.apply(className)).append(';');
                    i = semi + 1;
                } else {
                    result.append(descriptor.charAt(i));
                    i++;
                }
            } else {
                result.append(descriptor.charAt(i));
                i++;
            }
        }
        return result.toString();
    }
    
    /**
     * Transform a refmap.json file (dev names to obfuscated names). Refmap format varies
     * by Mixin version; not yet implemented, returns the input unchanged.
     */
    public String transformRefmap(String refmapJson) {
        return refmapJson;
    }
    
    /**
     * Transform a Mixin config JSON file.
     * Strips mixin entries that reference classes with broken targets
     * (removed methods, removed inner classes, etc) that would crash
     * the mixin system during application.
     *
     * @param configJson the mixin config JSON string
     * @param classDataLookup a function to get class bytes by internal name (package/Class),
     *                        or null if class analysis is not available
     * @return the transformed JSON with broken mixins stripped
     */
    public String transformMixinConfig(String configJson, Map<String, byte[]> classDataLookup) {
        if (classDataLookup == null || classDataLookup.isEmpty()) {
            return configJson;
        }

        String packagePrefix = extractJsonString(configJson, "package");
        if (packagePrefix == null) {
            return configJson;
        }

        String packagePath = packagePrefix.replace('.', '/');

        configJson = stripBrokenMixinEntries(configJson, "mixins", packagePath, classDataLookup);
        configJson = stripBrokenMixinEntries(configJson, "client", packagePath, classDataLookup);
        configJson = stripBrokenMixinEntries(configJson, "server", packagePath, classDataLookup);

        return configJson;
    }

    /**
     * Convenience overload for when no class data is available.
     */
    public String transformMixinConfig(String configJson) {
        return configJson;
    }

    /**
     * Process the named mixin array per class: (1) relocate annotation targets via redirect
     * maps, (2) partial-strip methods that reference removed APIs, (3) full-strip only when
     * every handler is broken or the class itself can't load.
     */
    private String stripBrokenMixinEntries(String json, String arrayKey, String packagePath,
                                            Map<String, byte[]> classDataLookup) {
        // "client": ["entry1", "entry2", ...]
        Pattern arrayPattern = Pattern.compile(
            "\"" + arrayKey + "\"\\s*:\\s*\\[([^\\]]*)]",
            Pattern.DOTALL
        );

        Matcher matcher = arrayPattern.matcher(json);
        if (!matcher.find()) {
            return json;
        }

        String arrayContent = matcher.group(1);

        Pattern entryPattern = Pattern.compile("\"([^\"]+)\"");
        Matcher entryMatcher = entryPattern.matcher(arrayContent);

        List<String> validEntries = new ArrayList<>();
        List<String> removedEntries = new ArrayList<>();
        int relocated = 0;
        int partiallyStripped = 0;

        while (entryMatcher.find()) {
            String mixinClassName = entryMatcher.group(1);
            String fullClassPath = packagePath + "/" + mixinClassName.replace('.', '/');

            byte[] classData = classDataLookup.get(fullClassPath + ".class");
            if (classData == null) {
                classData = classDataLookup.get(fullClassPath);
            }

            if (classData == null) {
                // no class data: keep it and let the mixin system handle it
                validEntries.add(mixinClassName);
                continue;
            }

            // phase 1: relocate (rewrite targets via redirect maps)
            byte[] relocatedData = relocateMixinClass(classData, fullClassPath);
            boolean wasRelocated = (relocatedData != classData);

            // phase 2: partial strip (remove individual broken methods)
            PartialStripResult stripResult = partialStripMixin(
                wasRelocated ? relocatedData : classData, fullClassPath);

            if (stripResult.allBroken && !stripResult.isAccessorMixin) {
                // phase 3: full strip. Never strip accessor/invoker interfaces: that causes
                // IllegalClassLoadError when code references the mixin directly. With
                // required=false they fail to apply instead.
                removedEntries.add(mixinClassName);
                LOGGER.warn("Fully stripping mixin '{}' (all targets removed/broken)", mixinClassName);
            } else {
                validEntries.add(mixinClassName);

                // write the updated class back to the lookup so it lands in the JAR
                byte[] finalData = stripResult.modifiedData != null ? stripResult.modifiedData :
                                   (wasRelocated ? relocatedData : classData);
                classDataLookup.put(fullClassPath + ".class", finalData);

                if (wasRelocated) {
                    relocated++;
                    LOGGER.debug(RetromodLog.DETAIL, "Relocated mixin '{}' targets to new API names", mixinClassName);
                }
                if (stripResult.strippedMethods > 0) {
                    partiallyStripped++;
                    LOGGER.debug(RetromodLog.DETAIL, "Partially stripped mixin '{}': removed {} broken method(s), kept {} working",
                        mixinClassName, stripResult.strippedMethods, stripResult.keptMethods);
                }
            }
        }

        if (removedEntries.isEmpty() && relocated == 0 && partiallyStripped == 0) {
            return json;
        }

        if (relocated > 0) {
            LOGGER.debug(RetromodLog.DETAIL, "Relocated {} mixin(s) in '{}' array to use updated targets", relocated, arrayKey);
        }
        if (partiallyStripped > 0) {
            LOGGER.debug(RetromodLog.DETAIL, "Partially stripped {} mixin(s) in '{}' array (removed broken methods, kept working ones)",
                partiallyStripped, arrayKey);
        }
        if (!removedEntries.isEmpty()) {
            LOGGER.debug(RetromodLog.DETAIL, "Fully stripped {} mixin(s) from '{}' array: {}", removedEntries.size(), arrayKey, removedEntries);
        }

        StringBuilder newArray = new StringBuilder("\"" + arrayKey + "\": [");
        for (int i = 0; i < validEntries.size(); i++) {
            if (i > 0) newArray.append(",");
            newArray.append("\n    \"").append(validEntries.get(i)).append("\"");
        }
        if (!validEntries.isEmpty()) {
            newArray.append("\n  ");
        }
        newArray.append("]");

        return json.substring(0, matcher.start()) + newArray + json.substring(matcher.end());
    }

    /**
     * Result of partial mixin stripping.
     */
    private record PartialStripResult(
        boolean allBroken,      // true if ALL mixin methods are broken → full strip
        byte[] modifiedData,    // modified class bytes (null if no changes)
        int strippedMethods,    // number of methods removed
        int keptMethods,        // number of methods preserved
        boolean isAccessorMixin // true if mixin is an interface (@Accessor/@Invoker only)
    ) {
        PartialStripResult(boolean allBroken, byte[] modifiedData, int strippedMethods, int keptMethods) {
            this(allBroken, modifiedData, strippedMethods, keptMethods, false);
        }
    }

    /**
     * Relocate a mixin class by rewriting its annotation targets via the redirect maps
     * (method renames, class renames, descriptor updates). Returns the original data when
     * no relocation was needed.
     */
    private byte[] relocateMixinClass(byte[] classData, String className) {
        try {
            byte[] result = transformMixinClass(classData);
            if (result != classData) {
                LOGGER.debug("Relocated mixin targets in {}", className);
            }
            return result;
        } catch (Exception e) {
            LOGGER.debug("Failed to relocate mixin {}: {}", className, e.getMessage());
            return classData;
        }
    }

    /**
     * Remove individual broken methods from a mixin while keeping working ones, so the mod
     * keeps the handlers that don't reference removed APIs.
     */
    private PartialStripResult partialStripMixin(byte[] classData, String className) {
        try {
            ClassReader reader = new ClassReader(classData);
            ClassNode classNode = new ClassNode();
            reader.accept(classNode, 0);

            if (!isMixinClass(classNode)) {
                return new PartialStripResult(false, null, 0, classNode.methods.size());
            }

            List<MethodNode> brokenMethods = new ArrayList<>();
            List<MethodNode> workingMethods = new ArrayList<>();

            for (MethodNode method : classNode.methods) {
                if (method.name.equals("<init>") || method.name.equals("<clinit>")) {
                    workingMethods.add(method);
                    continue;
                }

                if (isMethodBroken(method, classNode)) {
                    brokenMethods.add(method);
                } else {
                    workingMethods.add(method);
                }
            }

            if (brokenMethods.isEmpty()) {
                // nothing broken: check class-level issues (superclass, @Shadow fields)
                if (hasClassLevelBreakage(classNode)) {
                    boolean isAccessor = (classNode.access & Opcodes.ACC_INTERFACE) != 0;
                    return new PartialStripResult(true, null, 0, 0, isAccessor);
                }
                return new PartialStripResult(false, null, 0, workingMethods.size());
            }

            long workingHandlers = workingMethods.stream()
                .filter(m -> !m.name.equals("<init>") && !m.name.equals("<clinit>"))
                .count();

            if (workingHandlers == 0) {
                // all handlers broken: full strip (interface accessor mixins flagged separately)
                boolean isAccessor = (classNode.access & Opcodes.ACC_INTERFACE) != 0;
                return new PartialStripResult(true, null, brokenMethods.size(), 0, isAccessor);
            }

            for (MethodNode broken : brokenMethods) {
                classNode.methods.remove(broken);
                LOGGER.debug("Stripped broken method '{}' from mixin {}", broken.name, className);
            }

            ClassWriter writer = new ClassWriter(0);
            classNode.accept(writer);
            byte[] modifiedData = writer.toByteArray();

            return new PartialStripResult(false, modifiedData, brokenMethods.size(), (int) workingHandlers);

        } catch (Exception e) {
            LOGGER.warn("Failed to partial-strip mixin {}: {}", className, e.getMessage());
            return new PartialStripResult(false, null, 0, 0);
        }
    }

    /** Whether a mixin method references a removed/unresolved method, field, or class. */
    private boolean isMethodBroken(MethodNode method, ClassNode classNode) {
        // bytecode references to removed methods/fields/classes
        if (method.instructions != null) {
            for (var insn : method.instructions) {
                if (insn instanceof MethodInsnNode methodInsn) {
                    String ref = methodInsn.owner + "." + methodInsn.name;
                    if (isKnownRemovedMethod(ref)) return true;
                } else if (insn instanceof FieldInsnNode fieldInsn) {
                    String ref = fieldInsn.owner + "." + fieldInsn.name;
                    if (isKnownRemovedField(ref)) return true;
                } else if (insn instanceof TypeInsnNode typeInsn) {
                    if (isKnownRemovedClass(typeInsn.desc)) return true;
                }
            }
        }

        // mixin annotation targets (visible and invisible)
        for (List<AnnotationNode> annotations : List.of(
                method.visibleAnnotations != null ? method.visibleAnnotations : List.<AnnotationNode>of(),
                method.invisibleAnnotations != null ? method.invisibleAnnotations : List.<AnnotationNode>of())) {
            for (AnnotationNode ann : annotations) {
                if (INJECT_DESC.equals(ann.desc) || REDIRECT_DESC.equals(ann.desc) ||
                    MODIFY_ARG_DESC.equals(ann.desc) || MODIFY_VAR_DESC.equals(ann.desc)) {
                    List<String> targets = extractAnnotationMethodTargets(ann);
                    for (String target : targets) {
                        if (isKnownRemovedMethod("." + target)) return true;
                        // intermediary name not in our mapping
                        if (hasUnresolvedIntermediaryName(target)) return true;
                    }
                    List<String> atTargets = extractAtTargets(ann);
                    for (String atTarget : atTargets) {
                        if (isKnownRemovedMethod(atTarget.replace(";", "."))) return true;
                        if (hasUnresolvedIntermediaryName(atTarget)) return true;
                    }
                }
                if (OVERWRITE_DESC.equals(ann.desc)) {
                    if (isKnownRemovedMethod("." + method.name)) return true;
                }
                if (SHADOW_DESC.equals(ann.desc)) {
                    if (intermediaryNamesAreStale()
                            && (method.name.startsWith("method_") || method.name.startsWith("field_"))) {
                        return true;
                    }
                }
                if (ACCESSOR_DESC.equals(ann.desc) || INVOKER_DESC.equals(ann.desc)) {
                    if (ann.values != null) {
                        for (int ai = 0; ai < ann.values.size(); ai += 2) {
                            if ("value".equals(ann.values.get(ai)) && ann.values.get(ai + 1) instanceof String val) {
                                if (intermediaryNamesAreStale()
                                        && (val.startsWith("method_") || val.startsWith("field_"))) {
                                    return true;
                                }
                            }
                        }
                    }
                    // return type referencing a removed class
                    if (intermediaryNamesAreStale()
                            && method.desc != null && method.desc.contains("class_")) {
                        return true;
                    }
                    // a polyfill type in the descriptor means the original type changed,
                    // so the accessor won't match the target field's new type
                    if (method.desc != null && method.desc.contains("com/retromod/polyfill/")) {
                        return true;
                    }
                }
            }
        }

        // return type referencing a removed class
        if (method.desc != null) {
            int retIdx = method.desc.lastIndexOf(')');
            if (retIdx >= 0) {
                String retType = method.desc.substring(retIdx + 1);
                if (retType.startsWith("L") && retType.endsWith(";")) {
                    String retClass = retType.substring(1, retType.length() - 1);
                    if (isKnownRemovedClass(retClass)) return true;
                }
            }
        }

        return false;
    }

    /** Class-level breakage affecting the whole mixin (removed superclass, @Shadow on removed targets). */
    private boolean hasClassLevelBreakage(ClassNode classNode) {
        if (classNode.superName != null && isKnownRemovedClass(classNode.superName)) {
            return true;
        }

        // @Shadow fields referencing removed types (visible and invisible)
        for (FieldNode field : classNode.fields) {
            for (List<AnnotationNode> annotations : List.of(
                    field.visibleAnnotations != null ? field.visibleAnnotations : List.<AnnotationNode>of(),
                    field.invisibleAnnotations != null ? field.invisibleAnnotations : List.<AnnotationNode>of())) {
                for (AnnotationNode ann : annotations) {
                    if (SHADOW_DESC.equals(ann.desc)) {
                        if (isKnownRemovedField("." + field.name)) return true;
                        if (intermediaryNamesAreStale() && field.name.startsWith("field_")) {
                            return true; // unresolved intermediary
                        }
                        if (field.desc != null && field.desc.startsWith("L") && field.desc.endsWith(";")) {
                            String fieldType = field.desc.substring(1, field.desc.length() - 1);
                            if (isKnownRemovedClass(fieldType)) return true;
                        }
                    }
                }
            }
        }

        return false;
    }

    /**
     * Check if a mixin class has broken references that would crash the mixin system.
     * Analyzes the class bytecode for references to removed methods, fields, or inner classes.
     * Also checks mixin annotation targets (@Inject method=, @Redirect target=, @Overwrite, @Shadow)
     * against known-removed and known-renamed APIs.
     */
    private boolean isMixinBroken(byte[] classData, String className) {
        try {
            ClassReader reader = new ClassReader(classData);
            ClassNode classNode = new ClassNode();
            reader.accept(classNode, 0);

            if (!isMixinClass(classNode)) {
                return false;
            }

            Set<String> referencedClasses = new HashSet<>();
            Set<String> referencedMethods = new HashSet<>();
            Set<String> referencedFields = new HashSet<>();

            // scan bytecode for class/method/field references
            for (MethodNode method : classNode.methods) {
                if (method.instructions == null) continue;

                for (var insn : method.instructions) {
                    if (insn instanceof MethodInsnNode methodInsn) {
                        referencedMethods.add(methodInsn.owner + "." + methodInsn.name + methodInsn.desc);
                        referencedClasses.add(methodInsn.owner);
                    } else if (insn instanceof FieldInsnNode fieldInsn) {
                        referencedFields.add(fieldInsn.owner + "." + fieldInsn.name);
                        referencedClasses.add(fieldInsn.owner);
                    } else if (insn instanceof TypeInsnNode typeInsn) {
                        referencedClasses.add(typeInsn.desc);
                    }
                }
            }

            // @Shadow field types
            for (FieldNode field : classNode.fields) {
                if (field.desc != null && field.desc.startsWith("L") && field.desc.endsWith(";")) {
                    String refClass = field.desc.substring(1, field.desc.length() - 1);
                    referencedClasses.add(refClass);
                }
            }

            // method return types
            for (MethodNode method : classNode.methods) {
                if (method.desc != null) {
                    int retIdx = method.desc.lastIndexOf(')');
                    if (retIdx >= 0) {
                        String retType = method.desc.substring(retIdx + 1);
                        if (retType.startsWith("L") && retType.endsWith(";")) {
                            String retClass = retType.substring(1, retType.length() - 1);
                            referencedClasses.add(retClass);
                        }
                    }
                }
            }

            // mixin annotation targets: @Inject(method=), @Redirect(target=),
            // @Overwrite/@Shadow with old names

            for (MethodNode method : classNode.methods) {
                if (method.visibleAnnotations != null) {
                    for (AnnotationNode ann : method.visibleAnnotations) {
                        if (OVERWRITE_DESC.equals(ann.desc)) {
                            // for @Overwrite the method name is the target
                            if (isKnownRemovedMethod("." + method.name)) {
                                LOGGER.debug("Mixin {} has @Overwrite on removed method: {}", className, method.name);
                                return true;
                            }
                        }
                    }
                }
            }

            for (MethodNode method : classNode.methods) {
                if (method.visibleAnnotations == null) continue;
                for (AnnotationNode ann : method.visibleAnnotations) {
                    if (INJECT_DESC.equals(ann.desc) || REDIRECT_DESC.equals(ann.desc) ||
                        MODIFY_ARG_DESC.equals(ann.desc) || MODIFY_VAR_DESC.equals(ann.desc)) {
                        List<String> targets = extractAnnotationMethodTargets(ann);
                        for (String target : targets) {
                            if (isKnownRemovedMethod("." + target)) {
                                LOGGER.debug("Mixin {} @Inject/@Redirect targets removed method: {}", className, target);
                                return true;
                            }
                        }
                        List<String> atTargets = extractAtTargets(ann);
                        for (String atTarget : atTargets) {
                            if (isKnownRemovedMethod(atTarget.replace(";", "."))) {
                                LOGGER.debug("Mixin {} @At targets removed method: {}", className, atTarget);
                                return true;
                            }
                        }
                    }
                }
            }

            // @Shadow fields by name
            for (FieldNode field : classNode.fields) {
                if (field.visibleAnnotations != null) {
                    for (AnnotationNode ann : field.visibleAnnotations) {
                        if (SHADOW_DESC.equals(ann.desc)) {
                            if (isKnownRemovedField("." + field.name)) {
                                LOGGER.debug("Mixin {} has @Shadow on removed field: {}", className, field.name);
                                return true;
                            }
                        }
                    }
                }
            }

            // referenced classes/methods/fields against the known-removed registries
            for (String refClass : referencedClasses) {
                if (isKnownRemovedClass(refClass)) {
                    LOGGER.debug("Mixin {} references removed class: {}", className, refClass);
                    return true;
                }
            }

            for (String refMethod : referencedMethods) {
                if (isKnownRemovedMethod(refMethod)) {
                    LOGGER.debug("Mixin {} references removed method: {}", className, refMethod);
                    return true;
                }
            }

            for (String refField : referencedFields) {
                if (isKnownRemovedField(refField)) {
                    LOGGER.debug("Mixin {} references removed field: {}", className, refField);
                    return true;
                }
            }

            return false;

        } catch (Exception e) {
            LOGGER.warn("Failed to analyze mixin class {}: {}", className, e.getMessage());
            return false;
        }
    }

    /**
     * Extract method target strings from @Inject/@Redirect annotations.
     */
    private List<String> extractAnnotationMethodTargets(AnnotationNode annotation) {
        List<String> targets = new ArrayList<>();
        if (annotation.values == null) return targets;

        for (int i = 0; i < annotation.values.size(); i += 2) {
            String key = (String) annotation.values.get(i);
            Object value = annotation.values.get(i + 1);

            if ("method".equals(key)) {
                if (value instanceof List<?> methods) {
                    for (Object m : methods) {
                        if (m instanceof String s) {
                            // Strip descriptor if present: "methodName(Largs;)V" -> "methodName"
                            int descIdx = s.indexOf('(');
                            targets.add(descIdx >= 0 ? s.substring(0, descIdx) : s);
                        }
                    }
                } else if (value instanceof String s) {
                    int descIdx = s.indexOf('(');
                    targets.add(descIdx >= 0 ? s.substring(0, descIdx) : s);
                }
            }
        }
        return targets;
    }

    /**
     * Extract @At target strings from an injection annotation.
     */
    private List<String> extractAtTargets(AnnotationNode annotation) {
        List<String> targets = new ArrayList<>();
        if (annotation.values == null) return targets;

        for (int i = 0; i < annotation.values.size(); i += 2) {
            String key = (String) annotation.values.get(i);
            Object value = annotation.values.get(i + 1);

            if ("at".equals(key)) {
                if (value instanceof AnnotationNode at) {
                    String target = extractAtTarget(at);
                    if (target != null) targets.add(target);
                } else if (value instanceof List<?> ats) {
                    for (Object at : ats) {
                        if (at instanceof AnnotationNode atNode) {
                            String target = extractAtTarget(atNode);
                            if (target != null) targets.add(target);
                        }
                    }
                }
            }
        }
        return targets;
    }

    /**
     * Extract the target string from a single @At annotation.
     */
    private String extractAtTarget(AnnotationNode at) {
        if (at.values == null) return null;
        for (int i = 0; i < at.values.size(); i += 2) {
            String key = (String) at.values.get(i);
            if ("target".equals(key) && at.values.get(i + 1) instanceof String s) {
                return s;
            }
        }
        return null;
    }

    // classes/methods removed between MC versions; referencing them crashes mixin application
    private static final Set<String> KNOWN_REMOVED_CLASSES = new HashSet<>();
    private static final Set<String> KNOWN_REMOVED_METHODS = new HashSet<>();
    private static final Set<String> KNOWN_REMOVED_FIELDS = new HashSet<>();

    static {
        // BufferBuilder inner class BuiltBuffer: removed in rendering rewrite
        KNOWN_REMOVED_CLASSES.add("net/minecraft/class_287$class_7433");

        // SimpleOptionsSubScreen: removed
        KNOWN_REMOVED_CLASSES.add("net/minecraft/class_5500");

        // Various removed screen/GUI classes
        KNOWN_REMOVED_CLASSES.add("net/minecraft/class_442"); // SocialInteractionsScreen in some versions
    }

    static {
        // MinecraftClient.scheduledTasks Queue: removed
        KNOWN_REMOVED_FIELDS.add("net/minecraft/class_310.field_17404");

        // BufferBuilder.building flag: removed in rendering rewrite
        KNOWN_REMOVED_FIELDS.add("net/minecraft/class_287.field_1556");

        // Mouse.cursorLocked: removed
        KNOWN_REMOVED_FIELDS.add("net/minecraft/class_315.field_1866");
    }

    static {
        // BufferBuilder.end() / build(): removed in rendering rewrite
        KNOWN_REMOVED_METHODS.add("net/minecraft/class_287.method_1326");

        // MinecraftClient removed methods
        KNOWN_REMOVED_METHODS.add("net/minecraft/class_310.method_18858");
        KNOWN_REMOVED_METHODS.add("net/minecraft/class_310.method_16901");

        // MinecraftClient.getFramerateLimit(): removed (Dynamic FPS crash)
        KNOWN_REMOVED_METHODS.add("net/minecraft/class_310.method_16009");

        // ReentrantThreadExecutor.send(): removed
        KNOWN_REMOVED_METHODS.add("net/minecraft/class_4093.method_18858");
        KNOWN_REMOVED_METHODS.add("net/minecraft/class_4093.method_16901");

        // Player.addAdditionalSaveData: removed (Carry On crash)
        KNOWN_REMOVED_METHODS.add("net/minecraft/class_1657.method_5652");

        // Note: method_569 (writeToFile), method_5647 (writeNbt), method_38244 (createNbt)
        // still exist with changed signatures. Redirect them instead of removing them.
    }

    /** Register a known-removed class (called during polyfill registration). */
    public static void registerRemovedClass(String internalName) {
        KNOWN_REMOVED_CLASSES.add(internalName);
    }

    /** Register a known-removed method (called during shim registration). */
    public static void registerRemovedMethod(String ownerAndName) {
        KNOWN_REMOVED_METHODS.add(ownerAndName);
    }

    private boolean isKnownRemovedClass(String internalName) {
        return KNOWN_REMOVED_CLASSES.contains(internalName);
    }

    private boolean isKnownRemovedField(String refField) {
        for (String removed : KNOWN_REMOVED_FIELDS) {
            if (refField.startsWith(removed)) {
                return true;
            }
        }
        return false;
    }

    private boolean isKnownRemovedMethod(String refMethod) {
        // refMethod is "owner.nameDesc"; the entries are "owner.name" prefixes
        for (String removed : KNOWN_REMOVED_METHODS) {
            if (refMethod.startsWith(removed)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether a method target still contains an intermediary name. A surviving
     * method_XXXX/class_XXXX means the target was removed from Minecraft and the
     * reference is broken.
     */
    private boolean hasUnresolvedIntermediaryName(String target) {
        if (target == null || !intermediaryNamesAreStale()) return false;
        if (target.contains("class_")) return true;
        int descIdx = target.indexOf('(');
        String methodPart;
        if (target.contains(";") && target.startsWith("L")) {
            // full reference: Lowner;methodName(desc)
            int semiIdx = target.indexOf(';');
            methodPart = descIdx >= 0 ? target.substring(semiIdx + 1, descIdx) : target.substring(semiIdx + 1);
        } else {
            methodPart = descIdx >= 0 ? target.substring(0, descIdx) : target;
        }
        return methodPart.startsWith("method_") || methodPart.startsWith("field_");
    }

    /**
     * Extract a string value from JSON by key name.
     */
    private String extractJsonString(String json, String key) {
        Pattern pattern = Pattern.compile("\"" + key + "\"\\s*:\\s*\"([^\"]+)\"");
        Matcher matcher = pattern.matcher(json);
        if (matcher.find()) {
            return matcher.group(1);
        }
        return null;
    }
}
