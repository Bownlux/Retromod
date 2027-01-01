/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.FuzzyMethodResolver;
import com.retromod.core.RetromodTransformer;
import com.retromod.util.McReflect;
import com.retromod.util.RetromodLog;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Repairs Mixin members whose target member is still on the host but changed shape in a way the
 * annotation alone cannot express. Every repair is proven against the indexed host jar, so a mod
 * already built for the host is left byte-identical.
 *
 * <p>The repairs are:
 * <ul>
 *   <li>A {@code @Shadow} or injector selector that names a method the host renamed is renamed
 *       through the registered method redirects, but only when the redirect's target exists on
 *       the host with the same descriptor.</li>
 *   <li>A {@code @Shadow} field the mixin only reads, whose host field kept its name but widened
 *       to a supertype (26.1 retyped {@code Camera.FORWARDS} from {@code Vector3f} to the
 *       read-only {@code Vector3fc}), is retyped and each read is cast back to the old type. The
 *       cast fails loudly if the host ever stores a different implementation.</li>
 *   <li>An {@code @Inject} handler whose target, a constructor included, dropped, added, or retyped parameters is retyped
 *       when the handler never reads the changed slots, or reads one that only narrowed to a subtype,
 *       at any injection point, since every point
 *       passes the target's own arguments. Unread captures are dropped, inserted and appended
 *       parameters are added, and an unread callback is switched between {@code CallbackInfo} and
 *       {@code CallbackInfoReturnable} to match the new return type. The result is one of the two
 *       layouts Mixin accepts: every target argument, or the callback alone. MixinExtras sugar
 *       parameters after the callback, such as {@code @Local}, keep their place. A handler that
 *       never touches {@code this} becomes static when its target did.</li>
 *   <li>A {@code @Shadow} method whose host shape grew, listed in {@code mixin-grown-shadows.tsv}
 *       with the target's own methods that supply any appended parameters, becomes a mixin-owned
 *       method that calls the host's method with those values and narrows a widened result back.
 *       Gravity Changer's {@code Player.isAboveGround()} and {@code ThrowableProjectile.getGravity()}
 *       shadows are two; each failure stopped a whole mixin.</li>
 *   <li>A {@code @Shadow} method the host replaced, whose old calls Retromod already sends to a
 *       static adapter, becomes a mixin-owned method that calls the same adapter. The 1.20.5
 *       {@code getAttribute(Attribute)} shadow in Porting Lib's {@code LivingEntityMixin} is one;
 *       its failure stopped the whole mixin from applying. Only class mixins qualify, because an
 *       accessor interface is not merged into its target.</li>
 *   <li>A {@code @Shadow} field the host widened from float to double, or int to long, is retyped,
 *       with each read narrowed back and each write widened: 26.3's {@code Entity.fallDistance}.</li>
 *   <li>A {@code @ModifyVariable} at {@code STORE} that picks its local only by type is removed when
 *       the host method later stores another type, unnamed in its local variable table, into the slot
 *       that held the handler's type, because Mixin would hand it that value and the target class
 *       would fail verification.</li>
 *   <li>An instance {@code @Inject} handler that reads {@code this} is removed when its target became
 *       static, because Mixin refuses it and with it the whole mixin: Gravity Changer's view vector
 *       handler on 26.3's static {@code Entity.calculateViewVector}.</li>
 *   <li>A class mixin whose superclass is no longer an ancestor of its target moves onto the
 *       target's superclass when every member it reaches through the old one, by either name,
 *       resolves the same way, it never uses the old one or a supertype only that one has as a
 *       type, and none of its methods would override a method only one of the two hierarchies
 *       declares: 26.4's amethyst clusters left {@code AmethystBlock}.</li>
 *   <li>A {@code @Shadow} field the target now inherits from a superclass is dropped, and the
 *       mixin's accesses name that superclass, unless the field is private, final and written, or
 *       package-private in another package: 26.2's slimes inherit {@code ID_SIZE}.</li>
 *   <li>A {@code @Shadow} field the mixin never reads or writes is dropped when the host has no
 *       field of that name and type. Such a declaration does nothing but fail validation, which
 *       took Palladium's whole entity selector mixin down when 1.20.5 turned
 *       {@code EntitySelectorParser.predicate} into a list. A mixin with nested classes keeps it,
 *       because Mixin copies those into the target with their accesses.</li>
 *   <li>The removed {@code LivingEntity.getCurrentSwingDuration()} shadow becomes a mixin-owned
 *       method that reads the 26.3 swing state.</li>
 *   <li>The removed {@code BuiltInRegistries.registerSimple(key, lifecycle, bootstrap)} shadow
 *       becomes a mixin-owned method that registers through {@code internalRegister}, unless the
 *       mixin's own code, or a class of its mod that code initializes, needs something the host
 *       lacks.</li>
 *   <li>A {@code @Shadow} method the mixin never calls is dropped when the host has no method of
 *       that name and descriptor, unless the mixin adds interfaces or has nested classes.</li>
 *   <li>A {@code Gui} selector or shadow follows the 26.1 {@code render...} to {@code extract...}
 *       HUD rename, and a {@code Gui} mixin moves to {@code Hud} on 26.2 when every member it
 *       uses moved there. A redirect's unread receiver becomes a {@code Hud}, a bare selector both
 *       classes declare follows the handler's own arguments, and {@code this} cast to {@code Gui}
 *       becomes {@code Minecraft.getInstance().gui}, the {@code Gui} that holds the {@code Hud}.</li>
 *   <li>A selector or shadow follows the renames {@link MixinSelectorRenames} proves: the rows of
 *       its table and the same 26.1 {@code extract...} rename across the GUI package.</li>
 *   <li>A handler on an overloaded name is retyped to the one overload its captured arguments
 *       fit, and the selector names that overload. When several fit, the overload Mixin picks for
 *       the bare name wins if it takes exactly the captured arguments.</li>
 *   <li>An {@code INVOKE} target that lost every parameter, as the movement input's
 *       {@code tick(boolean, float)} did, is retargeted. A redirect or wrap handler drops the old
 *       arguments when it only passes them on to the original call.</li>
 *   <li>A compiler-made bridge method that only forwards to a host method the host no longer has is
 *       removed; nothing calls it on the new host.</li>
 *   <li>A {@code @ModifyReturnValue} handler whose only target now returns another type is
 *       removed, because Mixin refuses it and the refusal leaves the target class half changed.</li>
 *   <li>An {@code @Inject} handler written for a void target that may cancel is removed when its only
 *       target now returns an object, for the same reason.</li>
 *   <li>An {@code @Inject} handler with MixinExtras sugar parameters whose only target still refuses
 *       its layout is removed. MixinExtras strips the sugar before Mixin checks the layout, so the
 *       refusal leaves a merged handler that reads parameters it no longer has, and the target class
 *       fails verification when it loads (Moonlight's {@code getMobsAt} handler on 26.3).</li>
 * </ul>
 *
 * <p>It declines anything it cannot prove: overloaded targets, multiple targets, a handler that
 * reads a dropped capture or a capture two host arguments could fill, {@code locals} capture,
 * sliced injection points, parameter annotations other than sugar after the callback, a
 * {@code @Local} whose type a changed parameter has, a generic {@code LocalRef} sugar parameter
 * (its type argument lives in the Signature a retype drops), a {@code @Local} index the new
 * parameters may move, and {@code remap = false} scopes, except a {@code Hud} move whose selectors
 * name the successor's own methods as written.
 */
public final class MixinHostDriftRepair {

    private static final Logger LOGGER = LoggerFactory.getLogger("retromod-mixin");

    private static final String MIXIN_DESC = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final String SHADOW_DESC = "Lorg/spongepowered/asm/mixin/Shadow;";
    private static final String UNIQUE_DESC = "Lorg/spongepowered/asm/mixin/Unique;";
    private static final String INJECT_DESC = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    private static final String INJECTION_PREFIX = "Lorg/spongepowered/asm/mixin/injection/";
    private static final String MIXINEXTRAS_INJECTOR_PREFIX = "Lcom/llamalad7/mixinextras/injector/";
    private static final String GUI = "net/minecraft/client/gui/Gui";
    private static final String CALLBACK_INFO =
            "org/spongepowered/asm/mixin/injection/callback/CallbackInfo";
    private static final String CALLBACK_INFO_RETURNABLE =
            "org/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable";
    private static final String SUGAR_PREFIX = "Lcom/llamalad7/mixinextras/sugar/";
    private static final String LOCAL_DESC = SUGAR_PREFIX + "Local;";
    private static final String REF_PACKAGE = "com/llamalad7/mixinextras/sugar/ref/";
    private static final String GENERIC_REF = REF_PACKAGE + "LocalRef";
    private static final String ITEM = "net/minecraft/world/item/Item";
    private static final String MODIFY_RETURN_VALUE_DESC =
            "Lcom/llamalad7/mixinextras/injector/ModifyReturnValue;";
    private static final String COERCE_DESC = "Lorg/spongepowered/asm/mixin/injection/Coerce;";

    private static final String LIVING_ENTITY = "net/minecraft/world/entity/LivingEntity";
    private static final String ITEM_STACK = "net/minecraft/world/item/ItemStack";
    private static final String SWING_ANIMATION = "net/minecraft/world/item/component/SwingAnimation";
    private static final String SWING_DESCRIPTION = "net/minecraft/world/entity/LivingEntity$SwingDescription";
    private static final String MODIFIED_SWING_DURATION = "(L" + SWING_ANIMATION + ";)I";

    private final FuzzyMethodResolver host;
    private final Map<RetromodTransformer.MethodKey, RetromodTransformer.MethodTarget> redirects;
    private final Map<String, String> classRedirects;
    private final Function<String, byte[]> jarClasses;
    private final com.retromod.core.RequiredLibraries libraries;

    public MixinHostDriftRepair(FuzzyMethodResolver host,
            Map<RetromodTransformer.MethodKey, RetromodTransformer.MethodTarget> redirects,
            Map<String, String> classRedirects) {
        this(host, redirects, classRedirects, null);
    }

    /** As above, with the classes of the mixin's jar, before translation, for the repairs that check what the mixin loads. */
    public MixinHostDriftRepair(FuzzyMethodResolver host,
            Map<RetromodTransformer.MethodKey, RetromodTransformer.MethodTarget> redirects,
            Map<String, String> classRedirects, Function<String, byte[]> jarClasses) {
        this(host, redirects, classRedirects, jarClasses, com.retromod.core.RequiredLibraries.NONE);
    }

    /** As above, where those repairs may also read the classes of the library mods the jar declares as required. */
    public MixinHostDriftRepair(FuzzyMethodResolver host,
            Map<RetromodTransformer.MethodKey, RetromodTransformer.MethodTarget> redirects,
            Map<String, String> classRedirects, Function<String, byte[]> jarClasses,
            com.retromod.core.RequiredLibraries libraries) {
        this.host = host;
        this.redirects = redirects == null ? Map.of() : redirects;
        this.classRedirects = classRedirects == null ? Map.of() : classRedirects;
        this.jarClasses = jarClasses;
        this.libraries = libraries;
    }

    /** Applies every proven repair and returns the input unchanged when none applies. */
    public byte[] apply(byte[] classBytes) {
        if (classBytes == null) return classBytes;
        // Runs even without an index, so a deferred ItemInHandRenderer mixin is still disabled.
        classBytes = MixinFirstPersonRendererAdapter.adapt(classBytes, host);
        if (host == null || !host.isIndexed()) return classBytes;
        ClassNode classNode = new ClassNode();
        try {
            new ClassReader(classBytes).accept(classNode, 0);
        } catch (RuntimeException e) {
            return classBytes;
        }
        int retargeted = redirectStringTargets(classNode);
        String target = soleRemappedTarget(classNode);
        if (target == null || !host.hasClass(target)) {
            return retargeted == 0 ? classBytes : write(classNode, classBytes, retargeted, String.valueOf(target));
        }

        int split = retargetSplitSuccessor(classNode, target);
        if (split > 0) target = soleRemappedTarget(classNode);

        int repairs = retargeted + split + rebaseDetachedSuperclass(classNode, target) + renameShadowMethods(classNode, target)
                + bridgeAdaptedShadowMethods(classNode, target)
                + bridgeGrownShadowMethods(classNode, target)
                + renameInjectorSelectors(classNode, target)
                + dropRefusedReturnModifiers(classNode, target)
                + dropCancellingHandlersOnObjectResults(classNode, target)
                + dropSlotSharingStoreModifiers(classNode, target)
                + renamePrefixedShadowFields(classNode, target)
                + widenReadOnlyShadowFields(classNode, target)
                + widenPrimitiveShadowFields(classNode, target)
                + dropInheritedShadowMethods(classNode, target)
                + dropInheritedShadowFields(classNode, target)
                + dropUnreferencedShadowFields(classNode, target)
                + bridgeSwingDuration(classNode, target)
                + bridgeLifecycleRegisterSimple(classNode, target)
                + dropDeadCompilerBridges(classNode, target)
                // Last, so every bridge above has claimed the shadows it can still serve.
                + dropUnreferencedShadowMethods(classNode, target);
        // Each handler whose retype wakes its mixin, with its copy from before the retype.
        Map<MethodNode, MethodNode> woken = new LinkedHashMap<>();
        for (MethodNode method : classNode.methods) {
            if (repairInjectHandler(method, target, mayBecomeInstance(classNode, method), woken)) repairs++;
            if (repairGrownInvokeTarget(method)) repairs++;
            if (repairShrunkInvokeTarget(method)) repairs++;
        }
        // After the retype, so only a handler it could not fit is removed.
        repairs += dropRefusedSugarInjects(classNode, target);
        repairs += dropInstanceHandlersOnStaticTargets(classNode, target);
        // Last, so the check sees the mixin as it would apply.
        repairs -= keepUnlinkedWakeUps(classNode, target, woken);
        if (repairs == 0) return classBytes;
        return write(classNode, classBytes, repairs, target);
    }

    private static byte[] write(ClassNode classNode, byte[] original, int repairs, String target) {
        try {
            ClassWriter writer = new com.retromod.util.SafeClassWriter(ClassWriter.COMPUTE_FRAMES);
            classNode.accept(writer);
            LOGGER.debug(RetromodLog.DETAIL, "Repaired {} Mixin member(s) in {} for the host's current {} shape",
                    repairs, classNode.name, target);
            return writer.toByteArray();
        } catch (Throwable t) {
            LOGGER.debug("Could not verify host-drift repair in {} ({})", classNode.name, t.toString());
            return original;
        }
    }

    /**
     * Applies class redirects to string {@code @Mixin(targets = ...)} entries. The main remap
     * rewrites {@code Class} targets because they are type constants, but a target string is
     * plain annotation text, so a class that moved after the intermediary namespace (26.3's
     * {@code ItemInHandRenderer$HandRenderSelection}) kept its old name.
     */
    private int redirectStringTargets(ClassNode classNode) {
        int redirected = 0;
        for (List<AnnotationNode> list : Arrays.asList(classNode.visibleAnnotations,
                classNode.invisibleAnnotations)) {
            if (list == null) continue;
            for (AnnotationNode mixin : list) {
                if (!MIXIN_DESC.equals(mixin.desc) || !(value(mixin, "targets") instanceof List<?> names)) {
                    continue;
                }
                List<Object> rewritten = new ArrayList<>(names);
                for (int i = 0; i < rewritten.size(); i++) {
                    if (!(rewritten.get(i) instanceof String name)) continue;
                    String internal = name.replace('.', '/');
                    String moved = classRedirects.get(internal);
                    if (moved != null && !host.hasClass(internal) && host.hasClass(moved)) {
                        rewritten.set(i, moved);
                        redirected++;
                    }
                }
                if (redirected > 0) put(mixin, "targets", rewritten);
            }
        }
        return redirected;
    }

    // ---- superclass ----------------------------------------------------------------------------

    /** Rebases a class mixin onto its target's superclass when the host took the mixin's superclass out of the target's hierarchy. */
    private int rebaseDetachedSuperclass(ClassNode classNode, String target) {
        String oldSuper = classNode.superName;
        if ((classNode.access & Opcodes.ACC_INTERFACE) != 0 || oldSuper == null || "java/lang/Object".equals(oldSuper)
                || !host.hasClass(oldSuper) || host.isSubtypeOf(target, oldSuper)) {
            return 0;
        }
        // Mixin refuses a mixin whose superclass is not an ancestor of its target, as with 26.4's amethyst clusters,
        // which stopped extending AmethystBlock.
        List<String> parents = host.directSupertypes(target);
        String newSuper = parents.isEmpty() ? null : parents.get(0);
        if (newSuper == null || (host.classAccess(newSuper) & Opcodes.ACC_INTERFACE) != 0) return 0;
        // The superclasses and interfaces only one of the two superclasses brings; null when the index cannot list them.
        Set<String> oldOnly = supertypesOutside(oldSuper, newSuper);
        Set<String> newOnly = supertypesOutside(newSuper, oldSuper);
        if (oldOnly == null || newOnly == null) return 0;
        // The class signature may name the old superclass only as the superclass this replaces, and no other old-only type.
        if (classNode.signature != null && oldOnly.stream()
                .anyMatch(type -> timesNamed(classNode.signature, type) > (type.equals(oldSuper) ? 1 : 0))) {
            return 0;
        }
        // A value typed as an old-only type, such as this passed as one, would not be one once merged into the target.
        if (namesTypeOutsideSuperConstructor(classNode, oldSuper, oldOnly)) return 0;
        // A merged method declared by an old-only or new-only type would lose or gain an override, so each must resolve
        // to the same declaring class, or to none, from both superclasses.
        if (declaresAnyMergedMethod(classNode, oldOnly) || declaresAnyMergedMethod(classNode, newOnly)) return 0;
        // Every member the mixin reaches through the old superclass, by its name or by the mixin's own (javac's owner for an
        // inherited member reached through this), must resolve to the same declaring class from the new superclass.
        for (MethodNode method : classNode.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (!resolvesAlike(classNode, insn, oldSuper, newSuper)) return 0;
            }
        }
        classNode.superName = newSuper;
        if (classNode.signature != null) {
            classNode.signature = classNode.signature.replace("L" + oldSuper + "<", "L" + newSuper + "<")
                    .replace("L" + oldSuper + ";", "L" + newSuper + ";");
        }
        for (MethodNode method : classNode.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call && call.owner.equals(oldSuper)) call.owner = newSuper;
                if (insn instanceof FieldInsnNode access && access.owner.equals(oldSuper)) access.owner = newSuper;
            }
        }
        LOGGER.debug(RetromodLog.DETAIL, "Rebased the Mixin {} from {} onto {}, the superclass of its target {} on this host",
                classNode.name, oldSuper, newSuper, target);
        return 1;
    }

    /** Whether an instruction's member, when reached through the old superclass, resolves the same way through the new one. */
    private boolean resolvesAlike(ClassNode classNode, AbstractInsnNode insn, String oldSuper, String newSuper) {
        if (insn instanceof MethodInsnNode call) {
            // Mixin drops the mixin constructor's super(...) call, which it finds by its owner.
            if (call.owner.equals(oldSuper) && call.name.equals("<init>")) return true;
            return resolvesAlike(classNode, call.owner, call.name, call.desc, false, oldSuper, newSuper);
        }
        if (insn instanceof FieldInsnNode access) {
            return resolvesAlike(classNode, access.owner, access.name, access.desc, true, oldSuper, newSuper);
        }
        // A method handle keeps its owner, so one on the old superclass would still name it after the rebase.
        List<Object> constants = insn instanceof InvokeDynamicInsnNode indy ? Arrays.asList(indy.bsmArgs)
                : insn instanceof LdcInsnNode ldc ? List.of(ldc.cst) : List.of();
        for (Object constant : constants) {
            if (!(constant instanceof Handle handle)) continue;
            boolean field = handle.getTag() <= Opcodes.H_PUTSTATIC;
            if (handle.getOwner().equals(oldSuper)
                    || !resolvesAlike(classNode, handle.getOwner(), handle.getName(), handle.getDesc(), field, oldSuper, newSuper)) {
                return false;
            }
        }
        return true;
    }

    private boolean resolvesAlike(ClassNode classNode, String owner, String name, String desc, boolean field, String oldSuper,
            String newSuper) {
        boolean inherited = owner.equals(classNode.name) && (field
                ? classNode.fields.stream().noneMatch(f -> f.name.equals(name) && f.desc.equals(desc))
                : classNode.methods.stream().noneMatch(m -> m.name.equals(name) && m.desc.equals(desc)));
        if (!inherited && !owner.equals(oldSuper)) return true;
        String before = declaringClass(oldSuper, name, desc, field);
        return before != null && before.equals(declaringClass(newSuper, name, desc, field));
    }

    /** {@code type} and each of its superclasses and interfaces that {@code other} is not a subtype of, or null when one is not indexed. */
    private Set<String> supertypesOutside(String type, String other) {
        Set<String> outside = new LinkedHashSet<>();
        Deque<String> pending = new ArrayDeque<>(List.of(type));
        while (!pending.isEmpty()) {
            String current = pending.pop();
            // A supertype of other has only supertypes of other above it.
            if (outside.contains(current) || host.isSubtypeOf(other, current)) continue;
            // The index lists no supertypes of a class it does not hold, so the set would be incomplete.
            if (!host.hasClass(current)) return null;
            outside.add(current);
            pending.addAll(host.directSupertypes(current));
        }
        return outside;
    }

    /** How many times a generic signature names the class {@code type}. */
    private static int timesNamed(String signature, String type) {
        return signature.split(java.util.regex.Pattern.quote("L" + type) + "[<;]", -1).length - 1;
    }

    /** Whether one of {@code types} declares a method the mixin merges into its target with the same name and descriptor. */
    private boolean declaresAnyMergedMethod(ClassNode classNode, Set<String> types) {
        for (MethodNode method : classNode.methods) {
            // Shadows are not merged, and private and static methods and constructors override nothing.
            if ((method.access & (Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC)) != 0 || method.name.startsWith("<")
                    || hasAnnotation(method.visibleAnnotations, method.invisibleAnnotations, SHADOW_DESC)) {
                continue;
            }
            for (String type : types) {
                if (host.getDeclaredMethods(type).stream()
                        .anyMatch(m -> m.name().equals(method.name) && m.descriptor().equals(method.desc))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Whether the mixin names one of {@code types} anywhere but in the super constructor call Mixin drops. */
    private static boolean namesTypeOutsideSuperConstructor(ClassNode classNode, String oldSuper, Set<String> types) {
        java.util.function.Predicate<String> names = text -> text != null && types.stream().anyMatch(type ->
                text.equals(type) || text.contains("L" + type + ";") || text.contains("L" + type + "<"));
        // An interface the mixin lists is added to the target, which no longer inherits what the old superclass gave it.
        if (classNode.interfaces.stream().anyMatch(names)) return true;
        for (FieldNode field : classNode.fields) {
            if (names.test(field.desc) || names.test(field.signature)) return true;
        }
        for (MethodNode method : classNode.methods) {
            if (names.test(method.desc) || names.test(method.signature)) return true;
            if (method.localVariables != null) {
                for (LocalVariableNode local : method.localVariables) {
                    if (names.test(local.desc) || names.test(local.signature)) return true;
                }
            }
            if (method.tryCatchBlocks != null) {
                for (org.objectweb.asm.tree.TryCatchBlockNode handler : method.tryCatchBlocks) {
                    if (names.test(handler.type)) return true;
                }
            }
            for (AbstractInsnNode insn : method.instructions) {
                if (namesType(insn, oldSuper, names)) return true;
            }
        }
        return false;
    }

    /** Whether one instruction names the type in a descriptor, a type operand, a constant or a frame. */
    private static boolean namesType(AbstractInsnNode insn, String oldSuper, java.util.function.Predicate<String> names) {
        // A member owned by the old superclass is checked and moved by the rebase; one owned by another old-only type is not.
        if (insn instanceof MethodInsnNode call) {
            boolean superConstructor = call.owner.equals(oldSuper) && call.name.equals("<init>");
            return !superConstructor && (names.test(call.desc) || !call.owner.equals(oldSuper) && names.test(call.owner));
        }
        if (insn instanceof FieldInsnNode access) {
            return names.test(access.desc) || !access.owner.equals(oldSuper) && names.test(access.owner);
        }
        if (insn instanceof TypeInsnNode type) return names.test(type.desc);
        if (insn instanceof org.objectweb.asm.tree.MultiANewArrayInsnNode array) return names.test(array.desc);
        List<Object> values = new ArrayList<>();
        if (insn instanceof LdcInsnNode ldc) values.add(ldc.cst);
        if (insn instanceof InvokeDynamicInsnNode indy) {
            if (names.test(indy.desc)) return true;
            values.add(indy.bsm);
            values.addAll(Arrays.asList(indy.bsmArgs));
        }
        if (insn instanceof org.objectweb.asm.tree.FrameNode frame) {
            if (frame.local != null) values.addAll(frame.local);
            if (frame.stack != null) values.addAll(frame.stack);
        }
        for (Object value : values) {
            if (value instanceof Type type && names.test(type.getDescriptor())) return true;
            if (value instanceof Handle handle && (names.test(handle.getDesc()) || names.test("L" + handle.getOwner() + ";"))) {
                return true;
            }
            if (value instanceof String text && names.test(text)) return true;
        }
        return false;
    }

    /** The class on {@code owner}'s superclass chain that declares the member, or null when none on the chain does. */
    private String declaringClass(String owner, String name, String desc, boolean field) {
        String current = owner;
        for (int hop = 0; current != null && hop < 32; hop++) {
            boolean declares = field
                    ? host.getDeclaredFields(current).stream().anyMatch(f -> f.name().equals(name) && f.descriptor().equals(desc))
                    : host.getDeclaredMethods(current).stream().anyMatch(m -> m.name().equals(name) && m.descriptor().equals(desc));
            // The index holds only the host jar, so Object's own methods, which every chain ends in, are checked here.
            if (declares || !field && current.equals("java/lang/Object") && objectDeclares(name, desc)) return current;
            List<String> up = host.directSupertypes(current);
            current = up.isEmpty() ? null : up.get(0);
        }
        return null;
    }

    private static boolean objectDeclares(String name, String desc) {
        for (java.lang.reflect.Method method : Object.class.getDeclaredMethods()) {
            if (method.getName().equals(name) && Type.getMethodDescriptor(method).equals(desc)) return true;
        }
        return false;
    }

    // ---- selector and shadow renames -------------------------------------------------------

    /** Renames a {@code @Shadow} method whose host name moved and every in-class call to it. */
    private int renameShadowMethods(ClassNode classNode, String target) {
        int renamed = 0;
        for (MethodNode method : classNode.methods) {
            if (!hasAnnotation(method.visibleAnnotations, method.invisibleAnnotations, SHADOW_DESC)) {
                continue;
            }
            if (host.hasMethod(target, method.name, method.desc)) continue;
            String newName = renamedOnHost(target, method.name, method.desc);
            if (newName == null) continue;
            String oldName = method.name;
            method.name = newName;
            for (MethodNode caller : classNode.methods) {
                for (AbstractInsnNode insn : caller.instructions) {
                    if (insn instanceof MethodInsnNode call && call.owner.equals(classNode.name)
                            && call.name.equals(oldName) && call.desc.equals(method.desc)) {
                        call.name = newName;
                    }
                }
            }
            renamed++;
        }
        return renamed;
    }

    /**
     * Turns a {@code @Shadow} of a replaced host method into a call to the static adapter that
     * already serves the mod's ordinary calls to that method, so the shadow stops failing
     * validation and both paths behave the same.
     */
    private int bridgeAdaptedShadowMethods(ClassNode classNode, String target) {
        if ((classNode.access & Opcodes.ACC_INTERFACE) != 0) return 0;
        int bridged = 0;
        for (MethodNode method : classNode.methods) {
            if ((method.access & Opcodes.ACC_STATIC) != 0
                    || !hasAnnotation(method.visibleAnnotations, method.invisibleAnnotations, SHADOW_DESC)
                    || host.hasMethod(target, method.name, method.desc)) {
                continue;
            }
            RetromodTransformer.MethodTarget adapter =
                    redirects.get(new RetromodTransformer.MethodKey(target, method.name, method.desc));
            if (adapter == null || !adapter.owner().startsWith("com/retromod/")
                    || !takesReceiverThenArguments(adapter.desc(), method.desc)) {
                continue;
            }
            makeAdapterCall(method, adapter);
            bridged++;
        }
        return bridged;
    }

    // ---- shadows of methods whose host shape grew -------------------------------------------

    private static final String GROWN_SHADOWS = "/retromod/mixin-grown-shadows.tsv";
    private static final List<GrownShadow> GROWN_SHADOW_ROWS = loadGrownShadows();

    /** A host method that gained parameters, a wider result or a new name, with a supplier per added parameter. */
    record GrownShadow(String owner, String name, String oldDesc, String newName, String newDesc, List<String> suppliers) {}

    /** Turns a {@code @Shadow} of a method whose host shape grew into a mixin-owned method that calls the new shape. */
    private int bridgeGrownShadowMethods(ClassNode classNode, String target) {
        // Only class mixins qualify, because an accessor interface is not merged into its target.
        if ((classNode.access & Opcodes.ACC_INTERFACE) != 0) return 0;
        int bridged = 0;
        for (GrownShadow row : GROWN_SHADOW_ROWS) {
            if (!row.owner().equals(target)) continue;
            MethodNode shadow = findMethod(classNode, row.name(), row.oldDesc());
            if (shadow == null || (shadow.access & Opcodes.ACC_STATIC) != 0
                    || !hasAnnotation(shadow.visibleAnnotations, shadow.invisibleAnnotations, SHADOW_DESC)) {
                continue;
            }
            // The host must have dropped the old shape and offer the new member and every supplier to the target.
            if (host.hasMethod(target, row.name(), row.oldDesc())
                    || !callableOnTarget(target, row.newName() + row.newDesc())
                    || !row.suppliers().stream().allMatch(supplier -> callableOnTarget(target, supplier))) {
                continue;
            }
            // Mixin finds a shadow only on the target itself; an inherited member is reached through the target.
            if (declaredOnTarget(target, row.newName(), row.newDesc())
                    && findMethod(classNode, row.newName(), row.newDesc()) == null) {
                classNode.methods.add(shadowDeclaration(classNode, row.newName(), row.newDesc()));
            }
            removeAnnotation(shadow, SHADOW_DESC);
            addAnnotation(shadow, UNIQUE_DESC);
            shadow.access &= ~(Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE);
            shadow.instructions = grownShadowBody(classNode.name, row);
            shadow.tryCatchBlocks = new ArrayList<>();
            shadow.localVariables = null;
            bridged++;
        }
        return bridged;
    }

    /** Whether {@code member}, written {@code name(desc)}, is an instance method the target can call on itself. */
    private boolean callableOnTarget(String target, String member) {
        int paren = member.indexOf('(');
        String name = member.substring(0, paren);
        String desc = member.substring(paren);
        for (FuzzyMethodResolver.MethodInfo method : host.getMethodsInHierarchy(target)) {
            if (!method.name().equals(name) || !method.descriptor().equals(desc) || method.access() < 0) continue;
            boolean isStatic = (method.access() & Opcodes.ACC_STATIC) != 0;
            boolean isPrivate = (method.access() & Opcodes.ACC_PRIVATE) != 0;
            if (!isStatic && (!isPrivate || method.owner().equals(target))) return true;
        }
        return false;
    }

    private boolean declaredOnTarget(String target, String name, String desc) {
        for (FuzzyMethodResolver.MethodInfo method : host.getDeclaredMethods(target)) {
            if (method.name().equals(name) && method.descriptor().equals(desc)) return true;
        }
        return false;
    }

    /** A {@code @Shadow} of a host method; a concrete mixin, which cannot declare it abstract, gets a body Mixin discards. */
    private static MethodNode shadowDeclaration(ClassNode classNode, String name, String desc) {
        MethodNode shadow = new MethodNode(Opcodes.ACC_PROTECTED | Opcodes.ACC_ABSTRACT, name, desc, null, null);
        shadow.visibleAnnotations = new ArrayList<>(List.of(new AnnotationNode(SHADOW_DESC)));
        if ((classNode.access & Opcodes.ACC_ABSTRACT) != 0) return shadow;
        shadow.access = Opcodes.ACC_PROTECTED;
        Type returns = Type.getReturnType(desc);
        if (returns.getSort() != Type.VOID) {
            shadow.instructions.add(defaultValue(returns));
        }
        shadow.instructions.add(new InsnNode(returns.getOpcode(Opcodes.IRETURN)));
        return shadow;
    }

    private static AbstractInsnNode defaultValue(Type type) {
        return switch (type.getSort()) {
            case Type.LONG -> new InsnNode(Opcodes.LCONST_0);
            case Type.FLOAT -> new InsnNode(Opcodes.FCONST_0);
            case Type.DOUBLE -> new InsnNode(Opcodes.DCONST_0);
            case Type.OBJECT, Type.ARRAY -> new InsnNode(Opcodes.ACONST_NULL);
            default -> new InsnNode(Opcodes.ICONST_0);
        };
    }

    /** {@code return (old result) this.newName(old arguments..., this.supplier()...);} */
    private static InsnList grownShadowBody(String mixinName, GrownShadow row) {
        InsnList body = new InsnList();
        body.add(new VarInsnNode(Opcodes.ALOAD, 0));
        int slot = 1;
        for (Type argument : Type.getArgumentTypes(row.oldDesc())) {
            body.add(new VarInsnNode(argument.getOpcode(Opcodes.ILOAD), slot));
            slot += argument.getSize();
        }
        // Each added parameter is the value the old method read from the target itself.
        for (String supplier : row.suppliers()) {
            int paren = supplier.indexOf('(');
            body.add(new VarInsnNode(Opcodes.ALOAD, 0));
            body.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, mixinName, supplier.substring(0, paren),
                    supplier.substring(paren), false));
        }
        body.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, mixinName, row.newName(), row.newDesc(), false));
        Type oldResult = Type.getReturnType(row.oldDesc());
        Type newResult = Type.getReturnType(row.newDesc());
        if (!oldResult.equals(newResult)) {
            body.add(new InsnNode(newResult.getSort() == Type.DOUBLE ? Opcodes.D2F : Opcodes.L2I));
        }
        body.add(new InsnNode(oldResult.getOpcode(Opcodes.IRETURN)));
        return body;
    }

    /** The rows of {@code mixin-grown-shadows.tsv} whose shape change this repair can bridge. */
    static List<GrownShadow> loadGrownShadows() {
        List<GrownShadow> rows = new ArrayList<>();
        try (InputStream in = MixinHostDriftRepair.class.getResourceAsStream(GROWN_SHADOWS)) {
            if (in == null) return List.of();
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank() || line.startsWith("#")) continue;
                String[] cells = line.split("\\t");
                if (cells.length != 6) continue;
                List<String> suppliers = cells[5].equals("-") ? List.of() : List.of(cells[5].split(","));
                GrownShadow row = new GrownShadow(cells[0], cells[1], cells[2], cells[3], cells[4], suppliers);
                if (bridgeable(row)) rows.add(row);
            }
        } catch (IOException | RuntimeException unreadable) {
            LOGGER.debug("Could not read {}: {}", GROWN_SHADOWS, unreadable.toString());
        }
        return List.copyOf(rows);
    }

    /** Whether the new shape is the old parameters plus one of each supplier's type, and the same or a wider result. */
    private static boolean bridgeable(GrownShadow row) {
        Type[] before = Type.getArgumentTypes(row.oldDesc());
        Type[] after = Type.getArgumentTypes(row.newDesc());
        Type oldResult = Type.getReturnType(row.oldDesc());
        Type newResult = Type.getReturnType(row.newDesc());
        boolean widened = (oldResult.getSort() == Type.FLOAT && newResult.getSort() == Type.DOUBLE)
                || (oldResult.getSort() == Type.INT && newResult.getSort() == Type.LONG);
        if ((!oldResult.equals(newResult) && !widened) || after.length != before.length + row.suppliers().size()) {
            return false;
        }
        for (int i = 0; i < after.length; i++) {
            Type expected = i < before.length ? before[i]
                    : Type.getReturnType(row.suppliers().get(i - before.length));
            if (!after[i].equals(expected)) return false;
        }
        return true;
    }

    /** Whether {@code adapterDesc} is {@code (receiver, original arguments...)} with the same return. */
    private static boolean takesReceiverThenArguments(String adapterDesc, String methodDesc) {
        Type[] adapterArgs = Type.getArgumentTypes(adapterDesc);
        Type[] methodArgs = Type.getArgumentTypes(methodDesc);
        if (adapterArgs.length != methodArgs.length + 1
                || adapterArgs[0].getSort() != Type.OBJECT
                || !Type.getReturnType(adapterDesc).equals(Type.getReturnType(methodDesc))) {
            return false;
        }
        for (int i = 0; i < methodArgs.length; i++) {
            Type wanted = adapterArgs[i + 1];
            boolean widenedToObject = wanted.getDescriptor().equals("Ljava/lang/Object;")
                    && (methodArgs[i].getSort() == Type.OBJECT || methodArgs[i].getSort() == Type.ARRAY);
            if (!wanted.equals(methodArgs[i]) && !widenedToObject) return false;
        }
        return true;
    }

    private static void makeAdapterCall(MethodNode method, RetromodTransformer.MethodTarget adapter) {
        method.access &= ~(Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE);
        if (method.visibleAnnotations != null) method.visibleAnnotations.removeIf(a -> SHADOW_DESC.equals(a.desc));
        if (method.invisibleAnnotations != null) method.invisibleAnnotations.removeIf(a -> SHADOW_DESC.equals(a.desc));
        if (method.invisibleAnnotations == null) method.invisibleAnnotations = new ArrayList<>();
        method.invisibleAnnotations.add(new AnnotationNode(UNIQUE_DESC));
        method.tryCatchBlocks.clear();
        if (method.localVariables != null) method.localVariables.clear();

        InsnList body = new InsnList();
        // Once merged, this is the target, so the cast to the adapter's receiver type holds.
        body.add(new VarInsnNode(Opcodes.ALOAD, 0));
        body.add(new TypeInsnNode(Opcodes.CHECKCAST, Type.getArgumentTypes(adapter.desc())[0].getInternalName()));
        int slot = 1;
        for (Type argument : Type.getArgumentTypes(method.desc)) {
            body.add(new VarInsnNode(argument.getOpcode(Opcodes.ILOAD), slot));
            slot += argument.getSize();
        }
        body.add(new MethodInsnNode(Opcodes.INVOKESTATIC, adapter.owner(), adapter.name(), adapter.desc(), false));
        body.add(new InsnNode(Type.getReturnType(method.desc).getOpcode(Opcodes.IRETURN)));
        method.instructions = body;
        method.maxStack = slot + 1;
        method.maxLocals = slot;
    }

    /** Rewrites {@code method = "old(desc)"} selectors whose host method was renamed. */
    private int renameInjectorSelectors(ClassNode classNode, String target) {
        int renamed = 0;
        for (MethodNode method : classNode.methods) {
            for (AnnotationNode injector : injectors(method)) {
                if (Boolean.FALSE.equals(value(injector, "remap"))) continue;
                Object selectors = value(injector, "method");
                if (!(selectors instanceof List<?> list)) continue;
                List<Object> rewritten = new ArrayList<>(list);
                boolean changed = false;
                for (int i = 0; i < rewritten.size(); i++) {
                    if (!(rewritten.get(i) instanceof String selector)) continue;
                    String replacement = renamedSelector(target, selector);
                    if (replacement == null) {
                        replacement = tableRenamedSelector(target, selector);
                        // An @Inject handler must fit the renamed method, as it is or once retyped.
                        if (replacement != null && INJECT_DESC.equals(injector.desc)
                                && !handlerFollows(method, target, selector, replacement,
                                        mayBecomeInstance(classNode, method))) {
                            continue;
                        }
                    }
                    if (replacement != null) {
                        rewritten.set(i, replacement);
                        changed = true;
                    }
                }
                if (changed) {
                    put(injector, "method", rewritten);
                    renamed++;
                }
                for (AnnotationNode point : atPoints(injector)) {
                    if (value(point, "target") instanceof String invoke) {
                        String replacement = renamedInvokeTarget(invoke);
                        if (replacement != null) {
                            put(point, "target", replacement);
                            renamed++;
                        }
                    }
                }
            }
        }
        return renamed;
    }

    /**
     * Whether an {@code @Inject} handler fits the method {@code replacement} names: unchanged when
     * the descriptor stayed, otherwise as it is or after {@link #planInject}.
     */
    private boolean handlerFollows(MethodNode handler, String target, String selector, String replacement,
            boolean mayBecomeInstance) {
        int paren = replacement.indexOf('(');
        String name = paren < 0 ? replacement : replacement.substring(0, paren);
        String desc = paren < 0 ? null : replacement.substring(paren);
        FuzzyMethodResolver.MethodInfo live = null;
        for (FuzzyMethodResolver.MethodInfo method : host.getDeclaredMethods(target)) {
            if (!method.name().equals(name) || (desc != null && !method.descriptor().equals(desc))) continue;
            if (live != null) return false;
            live = method;
        }
        if (live == null) return false;
        int oldParen = selector.indexOf('(');
        if (oldParen >= 0 && selector.substring(oldParen).equals(live.descriptor())) return true;
        boolean fits = MixinRefmapTargetRepair.fits(checkedArguments(handler),
                (handler.access & Opcodes.ACC_STATIC) != 0, live);
        return fits || (retypableInject(handler) != null && planInject(handler, live, mayBecomeInstance) != null);
    }

    /** The handler's parameters without MixinExtras sugar, which is what Mixin checks against the target. */
    static List<Type> checkedArguments(MethodNode handler) {
        List<Type> arguments = new ArrayList<>();
        Type[] declared = Type.getArgumentTypes(handler.desc);
        for (int i = 0; i < declared.length; i++) {
            if (!isSugarParameter(handler, i)) arguments.add(declared[i]);
        }
        return arguments;
    }

    private static boolean isSugarParameter(MethodNode handler, int index) {
        return hasSugar(handler.visibleParameterAnnotations, index)
                || hasSugar(handler.invisibleParameterAnnotations, index);
    }

    private static boolean hasSugar(List<AnnotationNode>[] annotations, int index) {
        if (annotations == null || index >= annotations.length || annotations[index] == null) return false;
        for (AnnotationNode annotation : annotations[index]) {
            if (annotation.desc.startsWith(SUGAR_PREFIX)) return true;
        }
        return false;
    }

    /** Rewrites an {@code INVOKE} target {@code Lowner;name(desc)} whose host method was renamed. */
    private String renamedInvokeTarget(String invoke) {
        int semicolon = invoke.indexOf(';');
        int paren = invoke.indexOf('(');
        if (!invoke.startsWith("L") || semicolon < 0 || paren < semicolon) return null;
        String owner = invoke.substring(1, semicolon);
        String name = invoke.substring(semicolon + 1, paren);
        String desc = invoke.substring(paren);
        if (host.hasMethod(owner, name, desc)) return null;
        String newName = renamedOnHost(owner, name, desc);
        return newName == null ? null : "L" + owner + ";" + newName + desc;
    }

    private String renamedSelector(String target, String selector) {
        int paren = selector.indexOf('(');
        if (paren < 0) return renamedBareSelector(target, target, selector);
        if (paren == 0 || selector.indexOf(';') >= 0 && selector.indexOf(';') < paren) return null;
        String name = selector.substring(0, paren);
        String desc = selector.substring(paren);
        if (host.hasMethod(target, name, desc)) return null;
        String newName = renamedOnHost(target, name, desc);
        return newName == null ? null : newName + desc;
    }

    /**
     * A selector moved by {@link MixinSelectorRenames}: the new name, or name and descriptor when
     * the descriptor changed or the name is overloaded. The handler is retyped to it below.
     */
    private String tableRenamedSelector(String target, String selector) {
        int paren = selector.indexOf('(');
        String name = paren < 0 ? selector : selector.substring(0, paren);
        String desc = paren < 0 ? null : selector.substring(paren);
        if (name.isEmpty() || name.startsWith("<") || name.chars().anyMatch(c -> c == ';' || c == '*' || c == ':')) {
            return null;
        }
        if (desc != null && (!namesOnlyHostTypes(desc) || host.hasMethod(target, name, desc))) return null;
        if (desc == null && host.hasMethodName(target, name)) return null;
        FuzzyMethodResolver.MethodInfo renamed = MixinSelectorRenames.renamed(host, target, name, desc);
        if (renamed == null) return null;
        // A bare name picks the first overload, so a renamed overload keeps its descriptor.
        long sameName = host.getDeclaredMethods(target).stream().filter(m -> m.name().equals(renamed.name())).count();
        return desc == null && sameName == 1 ? renamed.name() : renamed.name() + renamed.descriptor();
    }

    /**
     * A bare selector name that {@code holder} no longer declares at all, renamed through the
     * redirects registered on {@code owner}. Only a same-descriptor rename that {@code holder}
     * proves counts, and every candidate must agree. That result carries the descriptor, so the
     * renamed selector cannot drift onto a different overload. Only a name no redirect covers
     * falls back to the {@code Gui} extract rule, which stays bare like the selector it replaces.
     */
    private String renamedBareSelector(String owner, String holder, String name) {
        boolean plainName = !name.isEmpty() && !name.startsWith("<")
                && name.chars().noneMatch(c -> c == ';' || c == ':' || c == '*' || c == '/');
        if (!plainName || host.hasMethodName(holder, name)) return null;
        String found = null;
        boolean registered = false;
        for (RetromodTransformer.MethodKey key : redirects.keySet()) {
            if (!key.owner().equals(owner) || !key.name().equals(name)) continue;
            registered = true;
            String newName = renamedName(owner, holder, name, key.desc());
            if (newName == null) continue;
            String qualified = newName + key.desc();
            if (found != null && !found.equals(qualified)) return null;
            found = qualified;
        }
        // A registered redirect names the descriptor, so when none resolves on holder the
        // name-only rule must not either: 26.2 Gui still declares extractRenderState, but with
        // (DeltaTracker, boolean, boolean) in place of the HUD entry point's parameters.
        if (found != null || registered) return found;
        return guiExtractName(owner, holder, name, null);
    }

    // ---- split target classes ----------------------------------------------------------------

    /**
     * Classes the host split in two, mapped to the class that received the members mods hook.
     * 26.2 moved the in-game HUD out of {@code Gui} into the new {@code Hud}, including the
     * extract entry point and {@code getFont}, with identical descriptors.
     */
    private static final Map<String, String> SPLIT_SUCCESSORS =
            Map.of(GUI, "net/minecraft/client/gui/Hud");

    /** Mixin member annotations the split retarget understands besides injectors. */
    private static final Set<String> SPLIT_PLAIN_MEMBERS = Set.of(SHADOW_DESC, UNIQUE_DESC,
            "Lorg/spongepowered/asm/mixin/Final;", "Lorg/spongepowered/asm/mixin/Mutable;");

    /**
     * Retargets a mixin onto the successor of a split class when every shadow and selector it
     * uses resolves on the successor and at least one of them left the old class. A shadow both
     * classes declare may stay, and {@code this} cast to the old class becomes the old class's
     * instance that holds the successor. A mixin that injects into a method the old class still
     * declares, needs a shadow only the old class has, casts anything else to it, implements an
     * interface, or carries an accessor, invoker, overwrite or injector type this repair does not
     * read is left alone, so a split can never move a mixin halfway.
     */
    private int retargetSplitSuccessor(ClassNode classNode, String target) {
        String successor = SPLIT_SUCCESSORS.get(target);
        if (successor == null || !host.hasClass(successor)) return 0;
        // An interface the mixin implements is added to its target, and other mod code reaches it
        // by casting an instance of the old class (minecraft.gui). Moving the mixin would make
        // that cast fail at runtime, so such a mixin stays on the old class.
        if (classNode.interfaces != null && !classNode.interfaces.isEmpty()) return 0;

        Map<MethodNode, String> shadowRenames = new LinkedHashMap<>();
        Map<AnnotationNode, List<Object>> selectorRewrites = new LinkedHashMap<>();
        Map<AnnotationNode, String> pointRewrites = new LinkedHashMap<>();
        List<MethodNode> receiverRetypes = new ArrayList<>();
        List<AbstractInsnNode> ownerCasts = new ArrayList<>();
        int moved = 0;
        for (FieldNode field : classNode.fields) {
            if (!hasAnnotation(field.visibleAnnotations, field.invisibleAnnotations, SHADOW_DESC)) continue;
            // A field both classes declare (such as the minecraft handle) does not block the move.
            if (!host.hasField(successor, field.name, field.desc)) return 0;
            if (!host.hasField(target, field.name, field.desc)) moved++;
        }
        for (MethodNode method : classNode.methods) {
            // The mixin's this, cast to the old class, becomes the old class's instance that holds the successor.
            List<AbstractInsnNode> casts = thisCastsTo(method, target);
            if (casts == null || (!casts.isEmpty() && !holdsSuccessor(target, successor))) return 0;
            ownerCasts.addAll(casts);
            List<AnnotationNode> injectors = injectors(method);
            for (List<AnnotationNode> list : Arrays.asList(method.visibleAnnotations,
                    method.invisibleAnnotations)) {
                if (list == null) continue;
                for (AnnotationNode annotation : list) {
                    boolean mixinMember = annotation.desc.startsWith("Lorg/spongepowered/asm/mixin/")
                            || annotation.desc.startsWith("Lcom/llamalad7/mixinextras/");
                    if (mixinMember && !SPLIT_PLAIN_MEMBERS.contains(annotation.desc)
                            && !injectors.contains(annotation)) {
                        return 0;
                    }
                }
            }
            if (hasAnnotation(method.visibleAnnotations, method.invisibleAnnotations, SHADOW_DESC)) {
                if (!host.hasMethod(successor, method.name, method.desc)) {
                    String renamed = renamedName(target, successor, method.name, method.desc);
                    if (renamed == null) return 0;
                    shadowRenames.put(method, renamed);
                    moved++;
                } else if (!host.hasMethod(target, method.name, method.desc)) {
                    moved++;
                }
            }
            for (AnnotationNode injector : injectors) {
                if (!(value(injector, "method") instanceof List<?> selectors) || selectors.isEmpty()) return 0;
                // A remap = false selector is used as written, so only a name the successor itself declares moves.
                boolean literal = Boolean.FALSE.equals(value(injector, "remap"));
                List<Object> rewritten = new ArrayList<>();
                for (Object selector : selectors) {
                    String relocated = selector instanceof String text
                            ? selectorOnSuccessor(target, successor, text) : null;
                    // A bare name both classes declare moves when the handler's own parameters show it was the HUD's.
                    if (relocated == null && selector instanceof String text && text.indexOf('(') < 0) {
                        relocated = selectorByHandlerShape(method, injector, target, successor, text);
                    }
                    if (relocated == null || (literal && !sameName((String) selector, relocated))) return 0;
                    rewritten.add(relocated);
                }
                selectorRewrites.put(injector, rewritten);
                for (AnnotationNode point : atPoints(injector)) {
                    // Mixin also reads owner.name(desc), the form remap = false points are often written in.
                    String reference = value(point, "target") instanceof String text ? qualifiedReference(text, target) : null;
                    if (reference == null) continue;
                    String relocated = referenceOnSuccessor(target, successor, reference);
                    if (relocated == null) return 0;
                    if (relocated.equals(reference)) continue;
                    pointRewrites.put(point, relocated);
                    // A handler that receives the moved call's receiver names the old class, which Mixin refuses.
                    Boolean retype = receiverRetype(method, injector, point, target, reference);
                    if (retype == null) return 0;
                    if (retype && !receiverRetypes.contains(method)) receiverRetypes.add(method);
                }
                // selectorOnSuccessor declines any selector the old class still declares.
                moved++;
            }
        }
        if (moved == 0) return 0;

        retargetMixinValue(classNode, target, successor);
        selectorRewrites.forEach((injector, selectors) -> put(injector, "method", selectors));
        pointRewrites.forEach((point, reference) -> put(point, "target", reference));
        for (MethodNode handler : receiverRetypes) retypeReceiver(handler, target, successor);
        for (AbstractInsnNode cast : ownerCasts) replaceWithHolder(classNode, cast, target);
        shadowRenames.forEach((shadow, newName) -> {
            String oldName = shadow.name;
            shadow.name = newName;
            for (MethodNode caller : classNode.methods) {
                for (AbstractInsnNode insn : caller.instructions) {
                    if (insn instanceof MethodInsnNode call && call.owner.equals(classNode.name)
                            && call.name.equals(oldName) && call.desc.equals(shadow.desc)) {
                        call.name = newName;
                    }
                }
            }
        });
        return 1;
    }

    /** The class a split's successor is held by, and the host call and field that reach that holder from anywhere. */
    private static final Map<String, String[]> SUCCESSOR_HOLDERS = Map.of(
            // 26.2's Minecraft builds one Hud and hands it to the Gui it keeps in its public gui field.
            "net/minecraft/client/gui/Hud", new String[] {"net/minecraft/client/Minecraft", "getInstance",
                    "()Lnet/minecraft/client/Minecraft;", "gui", "hud"});

    /** Each {@code checkcast} of {@code this} to {@code type} in the method, or null when it casts anything else to it. */
    private static List<AbstractInsnNode> thisCastsTo(MethodNode method, String type) {
        List<AbstractInsnNode> casts = new ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) {
            if (!(insn instanceof TypeInsnNode cast) || insn.getOpcode() != Opcodes.CHECKCAST || !cast.desc.equals(type)) continue;
            // Only the mixin's own instance has a known holder, so the cast must follow aload_0 in an instance method.
            AbstractInsnNode loaded = insn.getPrevious();
            while (loaded != null && loaded.getOpcode() < 0) loaded = loaded.getPrevious();
            if ((method.access & Opcodes.ACC_STATIC) != 0 || !(loaded instanceof VarInsnNode load)
                    || load.getOpcode() != Opcodes.ALOAD || load.var != 0) {
                return null;
            }
            casts.add(insn);
        }
        return casts;
    }

    /** Whether the host shows the holder the successor's table entry names: a static getter, its field of the old class, and that class's field of the successor. */
    private boolean holdsSuccessor(String target, String successor) {
        String[] holder = SUCCESSOR_HOLDERS.get(successor);
        return holder != null && host.hasMethod(holder[0], holder[1], holder[2])
                && host.hasField(holder[0], holder[3], "L" + target + ";")
                && host.hasField(target, holder[4], "L" + successor + ";");
    }

    /** Replaces {@code aload_0; checkcast target} with the holder of the successor, which is the old class's instance. */
    private static void replaceWithHolder(ClassNode classNode, AbstractInsnNode cast, String target) {
        String successor = SPLIT_SUCCESSORS.get(target);
        String[] holder = SUCCESSOR_HOLDERS.get(successor);
        MethodNode method = null;
        for (MethodNode candidate : classNode.methods) if (candidate.instructions.contains(cast)) method = candidate;
        AbstractInsnNode loaded = cast.getPrevious();
        while (loaded.getOpcode() < 0) loaded = loaded.getPrevious();
        InsnList holderLoad = new InsnList();
        holderLoad.add(new MethodInsnNode(Opcodes.INVOKESTATIC, holder[0], holder[1], holder[2], false));
        holderLoad.add(new FieldInsnNode(Opcodes.GETFIELD, holder[0], holder[3], "L" + target + ";"));
        method.instructions.insert(cast, holderLoad);
        method.instructions.remove(cast);
        method.instructions.remove(loaded);
    }

    /** Whether a relocated selector keeps the original's method name, so a remap = false selector still means what it says. */
    private static boolean sameName(String selector, String relocated) {
        int paren = selector.indexOf('(');
        int relocatedParen = relocated.indexOf('(');
        String name = paren < 0 ? selector : selector.substring(0, paren);
        return name.equals(relocatedParen < 0 ? relocated : relocated.substring(0, relocatedParen));
    }

    /** A point target on {@code target} in the {@code Lowner;member} form, or null for a point on any other class. */
    private static String qualifiedReference(String reference, String target) {
        if (reference.startsWith("L" + target + ";")) return reference;
        // owner.name(desc) or owner.name:desc, with the owner written with slashes or dots.
        String dotted = target.replace('/', '.');
        for (String owner : List.of(target, dotted)) {
            if (reference.startsWith(owner + ".") && reference.length() > owner.length() + 1) {
                return "L" + target + ";" + reference.substring(owner.length() + 1);
            }
        }
        return null;
    }

    /** The selector as the successor spells it, or {@code null} when it does not move cleanly. */
    private String selectorOnSuccessor(String target, String successor, String selector) {
        int paren = selector.indexOf('(');
        if (paren < 0) {
            if (host.hasMethodName(target, selector)) return null;
            if (host.hasMethodName(successor, selector)) return selector;
            return renamedBareSelector(target, successor, selector);
        }
        if (paren == 0 || selector.indexOf(';') >= 0 && selector.indexOf(';') < paren) return null;
        String name = selector.substring(0, paren);
        String desc = selector.substring(paren);
        if (host.hasMethod(target, name, desc)) return null;
        if (host.hasMethod(successor, name, desc)) return selector;
        String renamed = renamedName(target, successor, name, desc);
        return renamed == null ? null : renamed + desc;
    }

    private static final String WRAP_METHOD_DESC = "Lcom/llamalad7/mixinextras/injector/wrapmethod/WrapMethod;";

    /** The successor's method a bare selector meant, judged by the target arguments its handler takes, or null. */
    private String selectorByHandlerShape(MethodNode handler, AnnotationNode injector, String target, String successor,
            String name) {
        Type[] captures = handlerCaptures(handler, injector);
        if (captures == null) return null;
        // 26.2 left Gui an extractRenderState of other parameters, so the name alone cannot say which class a hook was
        // written for; a method of the old class that fits the handler keeps the hook there.
        for (FuzzyMethodResolver.MethodInfo method : host.getDeclaredMethods(target)) {
            if (method.name().equals(name) && Arrays.equals(Type.getArgumentTypes(method.descriptor()), captures)) return null;
        }
        // Only one successor method may fit: the handler's arguments exactly, or those less ones MixinSuppliedArguments fills.
        FuzzyMethodResolver.MethodInfo fit = null;
        int named = 0;
        for (FuzzyMethodResolver.MethodInfo method : host.getDeclaredMethods(successor)) {
            if (!method.name().equals(name)) continue;
            named++;
            Type[] args = Type.getArgumentTypes(method.descriptor());
            if (!Arrays.equals(args, captures) && !lessSuppliable(captures, args, successor)) continue;
            if (fit != null) return null;
            fit = method;
        }
        // The later passes that fill or drop arguments read a lone name as the one method it names.
        return fit == null ? null : named == 1 ? name : name + fit.descriptor();
    }

    /** The target arguments a handler captures: before the callback of an {@code @Inject}, before the operation of a {@code @WrapMethod}. */
    private static Type[] handlerCaptures(MethodNode handler, AnnotationNode injector) {
        Type[] args = Type.getArgumentTypes(handler.desc);
        int end = -1;
        if (injector.desc.equals(INJECT_DESC) && value(injector, "locals") == null) {
            end = callbackIndex(args);
        } else if (injector.desc.equals(WRAP_METHOD_DESC) && args.length > 0
                && args[args.length - 1].getDescriptor().equals("L" + OPERATION + ";")) {
            end = args.length - 1;
        }
        // A handler that captures no argument says nothing about which method it was written for.
        return end > 0 ? Arrays.copyOf(args, end) : null;
    }

    /** Whether {@code live} is {@code captures} in order with only types {@link MixinSuppliedArguments} fills on {@code owner} removed. */
    private boolean lessSuppliable(Type[] captures, Type[] live, String owner) {
        int next = 0;
        for (Type capture : captures) {
            if (next < live.length && capture.equals(live[next])) {
                next++;
            } else if (!suppliable(capture, owner) || Arrays.asList(live).contains(capture)) {
                return false;
            }
        }
        return next == live.length && captures.length > live.length;
    }

    private boolean suppliable(Type type, String owner) {
        for (MixinSuppliedArguments.Supply supply : MixinSuppliedArguments.SUPPLIES) {
            boolean owned = supply.owners().stream()
                    .anyMatch(o -> o.endsWith("/") ? owner.startsWith(o) : owner.equals(o));
            boolean callable = Arrays.stream(supply.calls()).allMatch(call -> host.hasMethod(call[0], call[1], call[2]));
            if (owned && callable && supply.type().equals(type.getDescriptor())) return true;
        }
        return false;
    }

    /**
     * An {@code @At} target {@code Lowner;member} on the split class, as it resolves after the
     * split: unchanged when the old class still declares it, moved to the successor when only the
     * successor does, and {@code null} when neither does.
     */
    private String referenceOnSuccessor(String target, String successor, String reference) {
        String member = reference.substring(target.length() + 2);
        int colon = member.indexOf(':');
        if (colon > 0) {
            String name = member.substring(0, colon);
            String desc = member.substring(colon + 1);
            if (host.hasField(target, name, desc)) return reference;
            return host.hasField(successor, name, desc) ? "L" + successor + ";" + member : null;
        }
        int paren = member.indexOf('(');
        if (paren <= 0) return null;
        String name = member.substring(0, paren);
        String desc = member.substring(paren);
        if (host.hasMethod(target, name, desc)) return reference;
        String moved = host.hasMethod(successor, name, desc)
                ? name : renamedName(target, successor, name, desc);
        return moved == null ? null : "L" + successor + ";" + moved + desc;
    }

    /** Whether a moved call's receiver, the handler's first parameter, is retyped: true, false when absent, null when read. */
    private static Boolean receiverRetype(MethodNode handler, AnnotationNode injector, AnnotationNode point,
            String target, String reference) {
        Type[] args = Type.getArgumentTypes(handler.desc);
        String oldType = "L" + target + ";";
        // A handler that does not take the old class's instance first has no receiver to follow the call.
        if (!takesReceiverFirst(injector.desc) || args.length == 0
                || !args[0].getDescriptor().equals(oldType)) {
            return false;
        }
        int paren = reference.indexOf('(');
        // Only a method call has a receiver here; a field reference or a call that also takes the old class is not proven.
        if (!"INVOKE".equals(value(point, "value")) || paren < 0
                || reference.substring(paren).startsWith("(" + oldType)) {
            return null;
        }
        // A handler that reads the receiver would get the successor where it used an instance of the old class.
        int slot = (handler.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
        return readsSlot(handler, slot) ? null : true;
    }

    /** Whether the injector's handler takes the redirected call's receiver as its first parameter. */
    private static boolean takesReceiverFirst(String injector) {
        return injector.equals(REDIRECT_DESC) || injector.equals(WRAP_OPERATION_DESC)
                || injector.equals(MIXINEXTRAS_INJECTOR_PREFIX + "ModifyReceiver;")
                || injector.equals(MIXINEXTRAS_INJECTOR_PREFIX + "WrapWithCondition;")
                || injector.equals(MIXINEXTRAS_INJECTOR_PREFIX + "v2/WrapWithCondition;");
    }

    /** Retypes a handler's unread first parameter from the split class to its successor. */
    private static void retypeReceiver(MethodNode handler, String target, String successor) {
        String oldType = "L" + target + ";";
        String newType = "L" + successor + ";";
        handler.desc = "(" + newType + handler.desc.substring(1 + oldType.length());
        if (handler.signature != null) {
            handler.signature = handler.signature.startsWith("(" + oldType)
                    ? "(" + newType + handler.signature.substring(1 + oldType.length()) : null;
        }
        int slot = (handler.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
        if (handler.localVariables == null) return;
        for (LocalVariableNode local : handler.localVariables) {
            if (local.index == slot && local.desc.equals(oldType)) local.desc = newType;
        }
    }

    private static void retargetMixinValue(ClassNode classNode, String from, String to) {
        for (List<AnnotationNode> list : Arrays.asList(classNode.visibleAnnotations,
                classNode.invisibleAnnotations)) {
            if (list == null) continue;
            for (AnnotationNode mixin : list) {
                if (!MIXIN_DESC.equals(mixin.desc)) continue;
                if (value(mixin, "value") instanceof List<?> types) {
                    List<Object> rewritten = new ArrayList<>(types);
                    rewritten.replaceAll(type -> type instanceof Type t && t.getInternalName().equals(from)
                            ? Type.getObjectType(to) : type);
                    put(mixin, "value", rewritten);
                }
                if (value(mixin, "targets") instanceof List<?> names) {
                    List<Object> rewritten = new ArrayList<>(names);
                    rewritten.replaceAll(name -> name instanceof String s
                            && s.replace('.', '/').equals(from) ? to : name);
                    put(mixin, "targets", rewritten);
                }
            }
        }
    }

    /** The redirect table's new name for a same-owner, same-descriptor rename the host proves. */
    private String renamedOnHost(String owner, String name, String desc) {
        return renamedName(owner, owner, name, desc);
    }

    /**
     * The new name a same-owner, same-descriptor redirect registered on {@code owner} gives this
     * method, when {@code holder} (the owner itself, or the successor of a split) declares it.
     */
    private String renamedName(String owner, String holder, String name, String desc) {
        RetromodTransformer.MethodTarget redirect =
                redirects.get(new RetromodTransformer.MethodKey(owner, name, desc));
        if (redirect != null && !redirect.devirtualize() && redirect.owner().equals(owner)
                && redirect.desc().equals(desc) && !redirect.name().equals(name)
                && host.hasMethod(holder, redirect.name(), desc)) {
            return redirect.name();
        }
        String extract = guiExtractName(owner, holder, name, desc);
        if (extract != null || !owner.equals(holder)) return extract;
        // Shadows and qualified selectors keep their descriptor, so only a same-descriptor rename fits.
        FuzzyMethodResolver.MethodInfo renamed = MixinSelectorRenames.renamed(host, owner, name, desc);
        return renamed != null && renamed.descriptor().equals(desc) ? renamed.name() : null;
    }

    /**
     * 26.1 renamed every in-game HUD step on {@code Gui} from {@code render...} to
     * {@code extract...} and kept the parameters ({@code renderFood} became {@code extractFood},
     * {@code renderSlot} became {@code extractSlot}, and the entry point {@code render} became
     * {@code extractRenderState}). Most of them are private, so no call redirect covers the HUD
     * mixins that target them. The new name counts only when {@code holder} declares it with the
     * same descriptor, or under that name at all for a bare selector ({@code desc == null}).
     */
    private String guiExtractName(String owner, String holder, String name, String desc) {
        if (!GUI.equals(owner) || !name.startsWith("render")) return null;
        String candidate = name.equals("render")
                ? "extractRenderState" : "extract" + name.substring("render".length());
        boolean declared = desc == null
                ? host.hasMethodName(holder, candidate) : host.hasMethod(holder, candidate, desc);
        return declared ? candidate : null;
    }

    // ---- read-only shadow field widening ---------------------------------------------------

    private int widenReadOnlyShadowFields(ClassNode classNode, String target) {
        int widened = 0;
        for (FieldNode field : classNode.fields) {
            if (!hasAnnotation(field.visibleAnnotations, field.invisibleAnnotations, SHADOW_DESC)) {
                continue;
            }
            if (host.hasField(target, field.name, field.desc)) continue;
            String widerDesc = widenedHostDescriptor(target, field.name, field.desc);
            if (widerDesc == null || writesField(classNode, field)) continue;

            String narrowType = Type.getType(field.desc).getInternalName();
            String oldDesc = field.desc;
            field.desc = widerDesc;
            field.signature = null;
            for (MethodNode method : classNode.methods) {
                for (AbstractInsnNode insn : method.instructions.toArray()) {
                    if (insn instanceof FieldInsnNode read && read.owner.equals(classNode.name)
                            && read.name.equals(field.name) && read.desc.equals(oldDesc)) {
                        read.desc = widerDesc;
                        method.instructions.insert(read, new TypeInsnNode(Opcodes.CHECKCAST, narrowType));
                    }
                }
            }
            widened++;
        }
        return widened;
    }

    /** The wider primitive a host field can keep its name under: float to double, int to long. */
    private static final Map<String, String> PRIMITIVE_WIDENINGS = Map.of("F", "D", "I", "J");

    /** Retypes a {@code @Shadow} field the host widened from float to double or int to long, such as 26.3's fallDistance. */
    private int widenPrimitiveShadowFields(ClassNode classNode, String target) {
        int widened = 0;
        for (FieldNode field : classNode.fields) {
            String wider = PRIMITIVE_WIDENINGS.get(field.desc);
            if (wider == null || !hasAnnotation(field.visibleAnnotations, field.invisibleAnnotations, SHADOW_DESC)
                    || host.hasField(target, field.name, field.desc) || !host.hasField(target, field.name, wider)) {
                continue;
            }
            // Reads narrow the host's value back and writes widen the mixin's, so the mixin's own code keeps its type.
            String narrow = field.desc;
            int narrowRead = narrow.equals("F") ? Opcodes.D2F : Opcodes.L2I;
            int widenWrite = narrow.equals("F") ? Opcodes.F2D : Opcodes.I2L;
            field.desc = wider;
            for (MethodNode method : classNode.methods) {
                for (AbstractInsnNode insn : method.instructions.toArray()) {
                    if (!(insn instanceof FieldInsnNode access) || !access.owner.equals(classNode.name)
                            || !access.name.equals(field.name) || !access.desc.equals(narrow)) {
                        continue;
                    }
                    access.desc = wider;
                    boolean read = access.getOpcode() == Opcodes.GETFIELD || access.getOpcode() == Opcodes.GETSTATIC;
                    if (read) {
                        method.instructions.insert(access, new InsnNode(narrowRead));
                    } else {
                        method.instructions.insertBefore(access, new InsnNode(widenWrite));
                    }
                }
            }
            widened++;
        }
        return widened;
    }

    /**
     * The host descriptor of a same-named field whose type is a proven supertype of the mixin's.
     * JOML's read-only views follow one fixed convention ({@code Vector3f} implements
     * {@code Vector3fc}), and JOML is not in the indexed Minecraft jar, so that pairing is
     * accepted by name. Game types must be proven by the indexed hierarchy.
     */
    private String widenedHostDescriptor(String owner, String name, String desc) {
        if (!desc.startsWith("L")) return null;
        String type = Type.getType(desc).getInternalName();
        if (type.startsWith("org/joml/") && !type.endsWith("c")) {
            String readOnly = "L" + type + "c;";
            if (host.hasField(owner, name, readOnly)) return readOnly;
        }
        for (String parent : host.directSupertypes(type)) {
            String parentDesc = "L" + parent + ";";
            if (host.hasField(owner, name, parentDesc) && host.isSubtypeOf(type, parent)) {
                return parentDesc;
            }
        }
        return null;
    }

    private int dropUnreferencedShadowFields(ClassNode classNode, String target) {
        // A nested class can use a shadow this class never names. Mixin copies it into the target
        // and points it there, so dropping the shadow would trade a clean rejection for a
        // NoSuchFieldError or NoSuchMethodError at run time.
        if (hasNestedClasses(classNode)) return 0;
        int before = classNode.fields.size();
        classNode.fields.removeIf(field ->
                hasAnnotation(field.visibleAnnotations, field.invisibleAnnotations, SHADOW_DESC)
                        && !host.hasField(target, field.name, field.desc)
                        && !referencesField(classNode, field));
        return before - classNode.fields.size();
    }

    /**
     * Renames a {@code @Shadow} field the host gave the {@code MAP_} prefix, such as 26.1 renaming a loot
     * function's {@code CODEC} to {@code MAP_CODEC}. Other prefixes often name a narrower or different
     * value, such as {@code ItemTags.BUTTONS} beside {@code WOODEN_BUTTONS}, so they are left for the shadow gate.
     */
    private int renamePrefixedShadowFields(ClassNode classNode, String target) {
        int renamed = 0;
        for (FieldNode field : classNode.fields) {
            if (!hasAnnotation(field.visibleAnnotations, field.invisibleAnnotations, SHADOW_DESC)
                    || host.hasField(target, field.name, field.desc)) {
                continue;
            }
            List<String> candidates = host.getDeclaredFields(target).stream()
                    .filter(f -> f.descriptor().equals(field.desc) && f.name().equals("MAP_" + field.name))
                    .map(FuzzyMethodResolver.FieldInfo::name).distinct().toList();
            if (candidates.size() != 1) continue;
            String oldName = field.name;
            field.name = candidates.get(0);
            for (MethodNode method : classNode.methods) {
                for (AbstractInsnNode insn : method.instructions) {
                    if (insn instanceof FieldInsnNode access && access.owner.equals(classNode.name) && access.name.equals(oldName)) {
                        access.name = field.name;
                    }
                }
            }
            renamed++;
        }
        return renamed;
    }

    /**
     * Drops a {@code @Shadow} method the host moved up to a superclass of the target, such as 26.2 moving
     * {@code Slime.getSize()} to {@code AbstractCubeMob}. Mixin looks shadows up in the target alone, while the
     * mixin's own calls, which Mixin points at the target, still reach the inherited method.
     */
    private int dropInheritedShadowMethods(ClassNode classNode, String target) {
        // A copied nested class could call the shadow through a path Mixin does not rewrite.
        if ((classNode.access & Opcodes.ACC_INTERFACE) != 0 || hasNestedClasses(classNode)) return 0;
        int before = classNode.methods.size();
        classNode.methods.removeIf(method ->
                hasAnnotation(method.visibleAnnotations, method.invisibleAnnotations, SHADOW_DESC)
                        && !method.name.startsWith("<")
                        && !declaresMethod(target, method.name, method.desc)
                        && inheritsReachable(target, method));
        return before - classNode.methods.size();
    }

    /** Drops a {@code @Shadow} field the target now inherits and points the mixin's accesses at the superclass that declares it. */
    private int dropInheritedShadowFields(ClassNode classNode, String target) {
        // A copied nested class could read the shadow through a path Mixin does not rewrite.
        if ((classNode.access & Opcodes.ACC_INTERFACE) != 0 || hasNestedClasses(classNode)) return 0;
        int dropped = 0;
        for (FieldNode field : new ArrayList<>(classNode.fields)) {
            if (!hasAnnotation(field.visibleAnnotations, field.invisibleAnnotations, SHADOW_DESC)
                    || field.name.startsWith("shadow$") || host.fieldAccess(target, field.name) >= 0) {
                continue;
            }
            // Mixin finds a shadowed field only in the target itself, while the JVM resolves an access through the superclass,
            // as 26.2's slimes inherit ID_SIZE from AbstractCubeMob.
            String declaring = inheritedFieldOwner(target, field, writesField(classNode, field));
            if (declaring == null) continue;
            for (MethodNode method : classNode.methods) {
                for (AbstractInsnNode insn : method.instructions) {
                    if (insn instanceof FieldInsnNode access && access.owner.equals(classNode.name)
                            && access.name.equals(field.name) && access.desc.equals(field.desc)) {
                        access.owner = declaring;
                    }
                }
            }
            classNode.fields.remove(field);
            dropped++;
        }
        return dropped;
    }

    /** The nearest superclass of the target that declares the field, when the target may use it as the mixin does. */
    private String inheritedFieldOwner(String target, FieldNode shadow, boolean written) {
        boolean shadowStatic = (shadow.access & Opcodes.ACC_STATIC) != 0;
        List<String> parents = host.directSupertypes(target);
        String current = parents.isEmpty() ? null : parents.get(0);
        for (int hop = 0; current != null && hop < 32; hop++) {
            int access = host.fieldAccess(current, shadow.name);
            if (access >= 0) {
                // The nearest field of that name is the one the JVM resolves, so any mismatch there ends the search.
                boolean fits = host.getDeclaredFields(current).stream()
                        .anyMatch(f -> f.name().equals(shadow.name) && f.descriptor().equals(shadow.desc));
                boolean sameKind = ((access & Opcodes.ACC_STATIC) != 0) == shadowStatic;
                // Only the declaring class may write a final field, so a shadow the mixin writes (a @Mutable one) stays.
                boolean writable = !written || (access & Opcodes.ACC_FINAL) == 0;
                // A package-private field is visible only to classes in its own package.
                boolean shared = (access & (Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED)) != 0;
                boolean visible = (access & Opcodes.ACC_PRIVATE) == 0 && (shared || packageOf(current).equals(packageOf(target)));
                return fits && sameKind && writable && visible ? current : null;
            }
            List<String> up = host.directSupertypes(current);
            current = up.isEmpty() ? null : up.get(0);
        }
        return null;
    }

    private static String packageOf(String internalName) {
        int slash = internalName.lastIndexOf('/');
        return slash < 0 ? "" : internalName.substring(0, slash);
    }

    private boolean declaresMethod(String owner, String name, String desc) {
        return host.getDeclaredMethods(owner).stream().anyMatch(m -> m.name().equals(name) && m.descriptor().equals(desc));
    }

    /** Whether a superclass of the target declares the method, not private and with the shadow's staticness. */
    private boolean inheritsReachable(String target, MethodNode shadow) {
        boolean shadowStatic = (shadow.access & Opcodes.ACC_STATIC) != 0;
        for (FuzzyMethodResolver.MethodInfo inherited : host.getMethodsInHierarchy(target)) {
            if (inherited.owner().equals(target) || !inherited.name().equals(shadow.name)
                    || !inherited.descriptor().equals(shadow.desc) || inherited.access() < 0) {
                continue;
            }
            boolean isPrivate = (inherited.access() & Opcodes.ACC_PRIVATE) != 0;
            boolean isStatic = (inherited.access() & Opcodes.ACC_STATIC) != 0;
            if (!isPrivate && isStatic == shadowStatic) return true;
        }
        return false;
    }

    /** Drops a {@code @Shadow} method the mixin never calls when the host has no such method. */
    private int dropUnreferencedShadowMethods(ClassNode classNode, String target) {
        // Such a shadow only fails validation, which takes the whole mixin down: Farmer's Delight
        // 1.20.1 declares getDispenseMethod(ItemStack), which later gained a Level parameter.
        // A shadow can also implement a method of an interface the mixin adds, which callers outside
        // the class reach, so a class that adds interfaces keeps every shadow, as one with nested
        // classes does for the reason given on the field drop above.
        if ((classNode.access & Opcodes.ACC_INTERFACE) != 0
                || (classNode.interfaces != null && !classNode.interfaces.isEmpty())
                || hasNestedClasses(classNode)) {
            return 0;
        }
        int before = classNode.methods.size();
        classNode.methods.removeIf(method ->
                hasAnnotation(method.visibleAnnotations, method.invisibleAnnotations, SHADOW_DESC)
                        && !host.hasMethod(target, method.name, method.desc)
                        && !referencesMethod(classNode, method));
        return before - classNode.methods.size();
    }

    /** Whether the mixin has inner or anonymous classes, which Mixin copies into the target. */
    private static boolean hasNestedClasses(ClassNode classNode) {
        if (classNode.nestMembers != null && !classNode.nestMembers.isEmpty()) return true;
        if (classNode.innerClasses == null) return false;
        String prefix = classNode.name + "$";
        return classNode.innerClasses.stream().anyMatch(inner -> inner.name.startsWith(prefix));
    }

    /** Whether any code in the class calls the method or takes a handle to it. */
    private static boolean referencesMethod(ClassNode classNode, MethodNode shadow) {
        for (MethodNode method : classNode.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call && call.owner.equals(classNode.name)
                        && call.name.equals(shadow.name) && call.desc.equals(shadow.desc)) {
                    return true;
                }
                if (insn instanceof InvokeDynamicInsnNode indy && namesMethod(indy.bsmArgs, classNode, shadow)) {
                    return true;
                }
                if (insn instanceof LdcInsnNode ldc && namesMethod(new Object[] {ldc.cst}, classNode, shadow)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean namesMethod(Object[] constants, ClassNode classNode, MethodNode shadow) {
        if (constants == null) return false;
        for (Object constant : constants) {
            if (constant instanceof Handle handle && handle.getOwner().equals(classNode.name)
                    && handle.getName().equals(shadow.name) && handle.getDesc().equals(shadow.desc)) {
                return true;
            }
        }
        return false;
    }

    private static boolean referencesField(ClassNode classNode, FieldNode field) {
        for (MethodNode method : classNode.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof FieldInsnNode access && access.owner.equals(classNode.name)
                        && access.name.equals(field.name)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean writesField(ClassNode classNode, FieldNode field) {
        for (MethodNode method : classNode.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof FieldInsnNode access
                        && (access.getOpcode() == Opcodes.PUTFIELD || access.getOpcode() == Opcodes.PUTSTATIC)
                        && access.owner.equals(classNode.name) && access.name.equals(field.name)) {
                    return true;
                }
            }
        }
        return false;
    }

    // ---- LivingEntity swing duration -------------------------------------------------------

    /**
     * 26.3 moved swing timing into {@code LivingEntity$SwingState} and replaced the private
     * {@code getCurrentSwingDuration()} with {@code getModifiedSwingDuration(SwingAnimation)}.
     * The bridge returns the running swing's duration, and otherwise the main-hand attack
     * animation's duration with the same haste and fatigue adjustment the old method applied.
     */
    private int bridgeSwingDuration(ClassNode classNode, String target) {
        if (!LIVING_ENTITY.equals(target) || (classNode.access & Opcodes.ACC_INTERFACE) != 0) return 0;
        MethodNode shadow = findMethod(classNode, "getCurrentSwingDuration", "()I");
        if (shadow == null
                || !hasAnnotation(shadow.visibleAnnotations, shadow.invisibleAnnotations, SHADOW_DESC)
                || host.hasMethod(LIVING_ENTITY, "getCurrentSwingDuration", "()I")
                || !host.hasMethod(LIVING_ENTITY, "getModifiedSwingDuration", MODIFIED_SWING_DURATION)
                || !host.hasMethod(LIVING_ENTITY, "getCurrentSwing", "()L" + SWING_DESCRIPTION + ";")
                || !host.hasMethod(LIVING_ENTITY, "getMainHandItem", "()L" + ITEM_STACK + ";")
                || !host.hasMethod(ITEM_STACK, "getAttackAnimation", "()L" + SWING_ANIMATION + ";")) {
            return 0;
        }

        if (findMethod(classNode, "getModifiedSwingDuration", MODIFIED_SWING_DURATION) == null) {
            MethodNode modified = new MethodNode(Opcodes.ACC_PROTECTED | Opcodes.ACC_ABSTRACT,
                    "getModifiedSwingDuration", MODIFIED_SWING_DURATION, null, null);
            modified.visibleAnnotations = new ArrayList<>(List.of(new AnnotationNode(SHADOW_DESC)));
            if ((classNode.access & Opcodes.ACC_ABSTRACT) == 0) {
                // A concrete mixin cannot declare an abstract shadow, so give it a body Mixin discards.
                modified.access = Opcodes.ACC_PROTECTED;
                modified.instructions.add(new InsnNode(Opcodes.ICONST_0));
                modified.instructions.add(new InsnNode(Opcodes.IRETURN));
                modified.maxStack = 1;
                modified.maxLocals = 2;
            }
            classNode.methods.add(modified);
        }

        removeAnnotation(shadow, SHADOW_DESC);
        addAnnotation(shadow, UNIQUE_DESC);
        shadow.access &= ~Opcodes.ACC_ABSTRACT;
        shadow.instructions = swingDurationBody(classNode.name);
        shadow.tryCatchBlocks = new ArrayList<>();
        shadow.localVariables = null;
        shadow.maxStack = 2;
        shadow.maxLocals = 2;
        return 1;
    }

    private static InsnList swingDurationBody(String mixinName) {
        InsnList body = new InsnList();
        LabelNode idle = new LabelNode();
        body.add(new VarInsnNode(Opcodes.ALOAD, 0));
        body.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, mixinName, "getCurrentSwing",
                "()L" + SWING_DESCRIPTION + ";", false));
        body.add(new VarInsnNode(Opcodes.ASTORE, 1));
        body.add(new VarInsnNode(Opcodes.ALOAD, 1));
        body.add(new JumpInsnNode(Opcodes.IFNULL, idle));
        body.add(new VarInsnNode(Opcodes.ALOAD, 1));
        body.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, SWING_DESCRIPTION, "durationTicks", "()I", false));
        body.add(new InsnNode(Opcodes.IRETURN));
        body.add(idle);
        body.add(new VarInsnNode(Opcodes.ALOAD, 0));
        body.add(new VarInsnNode(Opcodes.ALOAD, 0));
        body.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, mixinName, "getMainHandItem",
                "()L" + ITEM_STACK + ";", false));
        body.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, ITEM_STACK, "getAttackAnimation",
                "()L" + SWING_ANIMATION + ";", false));
        body.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, mixinName, "getModifiedSwingDuration",
                MODIFIED_SWING_DURATION, false));
        body.add(new InsnNode(Opcodes.IRETURN));
        return body;
    }

    // ---- BuiltInRegistries.registerSimple with a Lifecycle ----------------------------------

    private static final String BUILT_IN_REGISTRIES = "net/minecraft/core/registries/BuiltInRegistries";
    private static final String MAPPED_REGISTRY = "net/minecraft/core/MappedRegistry";
    private static final String L_RESOURCE_KEY = "Lnet/minecraft/resources/ResourceKey;";
    private static final String L_LIFECYCLE = "Lcom/mojang/serialization/Lifecycle;";
    private static final String L_BOOTSTRAP = "Lnet/minecraft/core/registries/BuiltInRegistries$RegistryBootstrap;";
    private static final String LIFECYCLE_REGISTER_SIMPLE =
            "(" + L_RESOURCE_KEY + L_LIFECYCLE + L_BOOTSTRAP + ")Lnet/minecraft/core/Registry;";
    private static final String INTERNAL_REGISTER = "(" + L_RESOURCE_KEY
            + "Lnet/minecraft/core/WritableRegistry;" + L_BOOTSTRAP + ")Lnet/minecraft/core/WritableRegistry;";
    private static final String MAPPED_REGISTRY_CTOR = "(" + L_RESOURCE_KEY + L_LIFECYCLE + "Z)V";

    /** Turns a shadow of the removed {@code registerSimple(key, lifecycle, bootstrap)} into a mixin-owned copy. */
    private int bridgeLifecycleRegisterSimple(ClassNode classNode, String target) {
        if (!BUILT_IN_REGISTRIES.equals(target) || (classNode.access & Opcodes.ACC_INTERFACE) != 0) return 0;
        MethodNode shadow = findMethod(classNode, "registerSimple", LIFECYCLE_REGISTER_SIMPLE);
        if (shadow == null || (shadow.access & Opcodes.ACC_STATIC) == 0
                || !hasAnnotation(shadow.visibleAnnotations, shadow.invisibleAnnotations, SHADOW_DESC)
                || host.hasMethod(BUILT_IN_REGISTRIES, "registerSimple", LIFECYCLE_REGISTER_SIMPLE)
                || !host.hasMethod(BUILT_IN_REGISTRIES, "internalRegister", INTERNAL_REGISTER)
                || !host.hasMethod(MAPPED_REGISTRY, "<init>", MAPPED_REGISTRY_CTOR)) {
            return 0;
        }
        // The repaired mixin runs in Bootstrap, before any mod loads, so a call or class that cannot
        // link ends the game there. Mixin rejected the unrepaired mixin and the game ran without it,
        // as it still does when this host lacks something its code, or a mod class it loads, uses.
        String missing = new MixinLinkCheck(host, classRedirects, jarClasses, libraries).firstMissing(classNode, shadow);
        if (missing != null) {
            LOGGER.debug(RetromodLog.DETAIL, "Left {} unrepaired: its code needs {}, which this host lacks",
                    classNode.name, missing);
            return 0;
        }

        // Shadow the private internalRegister, unless the mixin already does.
        if (findMethod(classNode, "internalRegister", INTERNAL_REGISTER) == null) {
            MethodNode internal = new MethodNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC,
                    "internalRegister", INTERNAL_REGISTER, null, null);
            internal.visibleAnnotations = new ArrayList<>(List.of(new AnnotationNode(SHADOW_DESC)));
            // A static shadow cannot be abstract, so it gets a body Mixin discards.
            internal.instructions.add(new InsnNode(Opcodes.ACONST_NULL));
            internal.instructions.add(new InsnNode(Opcodes.ARETURN));
            internal.maxStack = 1;
            internal.maxLocals = 3;
            classNode.methods.add(internal);
        }

        // TerraBlender 1.20.1 calls the removed overload from its own injection at the head of the
        // kept one, so delegating to the kept one would recurse. The copy builds the registry the
        // way the removed overload did. Mixin merges a static unique method only when it is private.
        removeAnnotation(shadow, SHADOW_DESC);
        addAnnotation(shadow, UNIQUE_DESC);
        shadow.access = (shadow.access & ~(Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED | Opcodes.ACC_ABSTRACT))
                | Opcodes.ACC_PRIVATE;
        shadow.instructions = lifecycleRegisterSimpleBody(classNode.name);
        shadow.tryCatchBlocks = new ArrayList<>();
        shadow.localVariables = null;
        shadow.maxStack = 6;
        shadow.maxLocals = 3;
        return 1;
    }

    /** {@code return internalRegister(key, new MappedRegistry<>(key, lifecycle, false), bootstrap);} */
    private static InsnList lifecycleRegisterSimpleBody(String mixinName) {
        InsnList body = new InsnList();
        body.add(new VarInsnNode(Opcodes.ALOAD, 0));
        body.add(new TypeInsnNode(Opcodes.NEW, MAPPED_REGISTRY));
        body.add(new InsnNode(Opcodes.DUP));
        body.add(new VarInsnNode(Opcodes.ALOAD, 0));
        body.add(new VarInsnNode(Opcodes.ALOAD, 1));
        body.add(new InsnNode(Opcodes.ICONST_0));
        body.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, MAPPED_REGISTRY, "<init>", MAPPED_REGISTRY_CTOR, false));
        body.add(new VarInsnNode(Opcodes.ALOAD, 2));
        body.add(new MethodInsnNode(Opcodes.INVOKESTATIC, mixinName, "internalRegister", INTERNAL_REGISTER, false));
        body.add(new InsnNode(Opcodes.ARETURN));
        return body;
    }

    // ---- compiler bridges to removed host methods ---------------------------------------------

    /**
     * Removes each compiler-made bridge method of the mixin that only forwards to a host method the host no longer
     * has, such as the {@code getShadowRadius(Entity)} bridge a mixin extending {@code LivingEntityRenderer} carried
     * in 1.21.1. Javac adds such a bridge for the generic signature of the class the mixin extends; nothing calls it
     * on the new host, where it would only fail to link.
     */
    private int dropDeadCompilerBridges(ClassNode classNode, String target) {
        int dropped = 0;
        for (java.util.Iterator<MethodNode> methods = classNode.methods.iterator(); methods.hasNext(); ) {
            MethodNode method = methods.next();
            int bridge = Opcodes.ACC_BRIDGE | Opcodes.ACC_SYNTHETIC;
            if ((method.access & bridge) != bridge) continue;
            // A bridge that still overrides a host method is called by host code, so it stays.
            if (host.hasMethod(target, method.name, method.desc)) continue;
            MethodInsnNode forwarded = forwardedHostCall(method);
            // The call must miss on the host, counting library and JDK ancestors, and not land on the mixin's own method.
            if (forwarded == null || host.hasMethod(forwarded.owner, forwarded.name, forwarded.desc)
                    || findMethod(classNode, forwarded.name, forwarded.desc) != null) {
                continue;
            }
            methods.remove();
            dropped++;
            LOGGER.debug("Removed the compiler bridge {}.{}{}, whose host method is gone", classNode.name, method.name, method.desc);
        }
        return dropped;
    }

    /** The bridge's one call when it names a Minecraft class the host has, or null. */
    private MethodInsnNode forwardedHostCall(MethodNode bridge) {
        MethodInsnNode only = null;
        for (AbstractInsnNode insn : bridge.instructions) {
            if (!(insn instanceof MethodInsnNode call)) continue;
            if (only != null) return null;
            only = call;
        }
        if (only == null || !only.owner.startsWith("net/minecraft/") || !host.hasClass(only.owner)) return null;
        return only;
    }

    // ---- INVOKE targets that gained trailing parameters -------------------------------------

    private static final String REDIRECT_DESC = "Lorg/spongepowered/asm/mixin/injection/Redirect;";

    /**
     * Retargets an {@code @Inject} or {@code @Redirect} whose {@code INVOKE} target gained
     * trailing parameters, for example 26.3's {@code swing(InteractionHand)} becoming
     * {@code swing(InteractionHand, SwingAnimation, boolean)}. An {@code @Inject} handler never
     * sees the invoked call's arguments, so only the target text changes. A {@code @Redirect}
     * handler also receives the new arguments, forwards them on its own pass-through call, and
     * returns that call's result where the old method returned nothing.
     */
    private boolean repairGrownInvokeTarget(MethodNode handler) {
        AnnotationNode injector = annotation(handler, INJECT_DESC);
        boolean redirect = false;
        if (injector == null) {
            injector = annotation(handler, REDIRECT_DESC);
            redirect = injector != null;
        }
        if (injector == null || Boolean.FALSE.equals(value(injector, "remap"))) return false;
        List<AnnotationNode> points = atPoints(injector);
        if (points.size() != 1 || !"INVOKE".equals(value(points.get(0), "value"))
                || !(value(points.get(0), "target") instanceof String invoke)) {
            return false;
        }
        int semicolon = invoke.indexOf(';');
        int paren = invoke.indexOf('(');
        if (!invoke.startsWith("L") || semicolon < 0 || paren < semicolon) return false;
        String owner = invoke.substring(1, semicolon);
        String name = invoke.substring(semicolon + 1, paren);
        String oldDesc = invoke.substring(paren);
        if (!host.hasClass(owner) || host.hasMethod(owner, name, oldDesc)) return false;

        String newDesc = grownDescriptor(owner, name, oldDesc);
        if (newDesc == null) return false;
        if (redirect && !regrowRedirectHandler(handler, owner, name, oldDesc, newDesc)) return false;
        put(points.get(0), "target", "L" + owner + ";" + name + newDesc);
        return true;
    }

    /** The host's only same-named descriptor that extends {@code oldDesc} with trailing parameters. */
    private String grownDescriptor(String owner, String name, String oldDesc) {
        Set<String> candidates = new java.util.LinkedHashSet<>();
        for (FuzzyMethodResolver.MethodInfo method : host.getMethodsInHierarchy(owner)) {
            if (method.name().equals(name) && (method.access() & Opcodes.ACC_STATIC) == 0) {
                candidates.add(method.descriptor());
            }
        }
        if (candidates.size() != 1) return null;
        String newDesc = candidates.iterator().next();
        Type[] oldArgs = Type.getArgumentTypes(oldDesc);
        Type[] newArgs = Type.getArgumentTypes(newDesc);
        Type oldReturn = Type.getReturnType(oldDesc);
        if (newArgs.length <= oldArgs.length
                || !Arrays.equals(oldArgs, Arrays.copyOf(newArgs, oldArgs.length))
                || (oldReturn.getSort() != Type.VOID && !oldReturn.equals(Type.getReturnType(newDesc)))) {
            return null;
        }
        return newDesc;
    }

    // ---- INVOKE targets that lost every parameter -----------------------------------------------

    private static final String WRAP_OPERATION_DESC = "Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;";
    private static final String OPERATION = "com/llamalad7/mixinextras/injector/wrapoperation/Operation";
    private static final String OPERATION_CALL = "([Ljava/lang/Object;)Ljava/lang/Object;";

    /**
     * Retargets an {@code @Inject}, {@code @Redirect} or {@code @WrapOperation} whose {@code INVOKE} target lost every
     * parameter, as the movement input's {@code tick(boolean, float)} became {@code tick()} in 1.21.2. An {@code @Inject}
     * only changes the target text. A redirect or wrap handler drops the old arguments when its only use of them is to
     * hand them to the original call: its own pass-through call, or the array it gives {@code Operation.call}. Any
     * other read of them declines, since nothing on the host can supply what they held.
     */
    private boolean repairShrunkInvokeTarget(MethodNode handler) {
        AnnotationNode injector = annotation(handler, INJECT_DESC);
        String kind = injector != null ? "inject" : null;
        if (injector == null && (injector = annotation(handler, REDIRECT_DESC)) != null) kind = "redirect";
        if (injector == null && (injector = annotation(handler, WRAP_OPERATION_DESC)) != null) kind = "wrap";
        if (injector == null || Boolean.FALSE.equals(value(injector, "remap"))) return false;
        List<AnnotationNode> points = atPoints(injector);
        if (points.size() != 1 || !"INVOKE".equals(value(points.get(0), "value"))
                || !(value(points.get(0), "target") instanceof String invoke)) {
            return false;
        }
        int semicolon = invoke.indexOf(';');
        int paren = invoke.indexOf('(');
        if (!invoke.startsWith("L") || semicolon < 0 || paren < semicolon) return false;
        String owner = invoke.substring(1, semicolon);
        String name = invoke.substring(semicolon + 1, paren);
        String oldDesc = invoke.substring(paren);
        if (Type.getArgumentTypes(oldDesc).length == 0 || !host.hasClass(owner) || host.hasMethod(owner, name, oldDesc)) {
            return false;
        }
        String newDesc = shrunkDescriptor(owner, name, oldDesc);
        if (newDesc == null) return false;
        if (!kind.equals("inject") && !dropPassedArguments(handler, kind.equals("wrap"), owner, name, oldDesc, newDesc)) {
            return false;
        }
        put(points.get(0), "target", "L" + owner + ";" + name + newDesc);
        return true;
    }

    /** The host's only same-named instance descriptor with no parameters and the old return, or null. */
    private String shrunkDescriptor(String owner, String name, String oldDesc) {
        Set<String> candidates = new java.util.LinkedHashSet<>();
        for (FuzzyMethodResolver.MethodInfo method : host.getMethodsInHierarchy(owner)) {
            if (method.name().equals(name) && (method.access() & Opcodes.ACC_STATIC) == 0) {
                candidates.add(method.descriptor());
            }
        }
        if (candidates.size() != 1) return null;
        String newDesc = candidates.iterator().next();
        boolean sameReturn = Type.getReturnType(newDesc).equals(Type.getReturnType(oldDesc));
        return Type.getArgumentTypes(newDesc).length == 0 && sameReturn ? newDesc : null;
    }

    /**
     * Drops the old call's arguments from a redirect or wrap handler, whose layout is the receiver, the old arguments,
     * and for a wrap the operation. Each argument may only be loaded to pass it on; otherwise nothing changes.
     */
    private static boolean dropPassedArguments(MethodNode handler, boolean wrap, String owner, String name,
            String oldDesc, String newDesc) {
        Type[] oldArgs = Type.getArgumentTypes(oldDesc);
        Type[] handlerArgs = Type.getArgumentTypes(handler.desc);
        int expected = 1 + oldArgs.length + (wrap ? 1 : 0);
        if ((handler.access & Opcodes.ACC_STATIC) != 0 || handlerArgs.length != expected
                || handler.visibleParameterAnnotations != null || handler.invisibleParameterAnnotations != null
                || !Arrays.equals(oldArgs, Arrays.copyOfRange(handlerArgs, 1, 1 + oldArgs.length))
                || (wrap && !handlerArgs[expected - 1].getInternalName().equals(OPERATION))
                || (!wrap && !Type.getReturnType(handler.desc).equals(Type.getReturnType(oldDesc)))) {
            return false;
        }
        int[] slots = slots(handlerArgs, 1);
        int receiver = slots[0];
        int[] dropped = Arrays.copyOfRange(slots, 1, 1 + oldArgs.length);
        // Find every load that only passes an old argument on; any other read of one declines.
        List<AbstractInsnNode> removals = new ArrayList<>();
        List<AbstractInsnNode> sizes = new ArrayList<>();
        List<MethodInsnNode> calls = new ArrayList<>();
        for (AbstractInsnNode insn : handler.instructions.toArray()) {
            if (!(insn instanceof MethodInsnNode call)) continue;
            if (!wrap && call.owner.equals(owner) && call.name.equals(name) && call.desc.equals(oldDesc)) {
                List<AbstractInsnNode> loads = passThroughLoads(call, dropped);
                if (loads == null) return false;
                removals.addAll(loads);
                calls.add(call);
            } else if (wrap && call.owner.equals(OPERATION) && call.name.equals("call") && call.desc.equals(OPERATION_CALL)) {
                AbstractInsnNode size = operationArray(call, receiver, dropped, removals);
                if (size == null) return false;
                sizes.add(size);
            }
        }
        for (AbstractInsnNode insn : handler.instructions) {
            if (insn instanceof VarInsnNode var && contains(dropped, var.var) && !removals.contains(insn)) return false;
            if (insn instanceof IincInsnNode inc && contains(dropped, inc.var)) return false;
        }
        if (removals.isEmpty()) return false;
        // Every check passed, so the handler is rewritten.
        for (AbstractInsnNode insn : removals) handler.instructions.remove(insn);
        for (MethodInsnNode call : calls) call.desc = newDesc;
        for (AbstractInsnNode size : sizes) handler.instructions.set(size, new InsnNode(Opcodes.ICONST_1));
        int oldParamEnd = parameterEnd(handlerArgs, slots);
        int droppedSize = 0;
        for (Type arg : oldArgs) droppedSize += arg.getSize();
        Map<Integer, Integer> slotMap = new LinkedHashMap<>();
        slotMap.put(0, 0);
        slotMap.put(receiver, receiver);
        if (wrap) slotMap.put(slots[expected - 1], slots[expected - 1] - droppedSize);
        remapLocals(handler, slotMap, oldParamEnd, -droppedSize);
        List<Type> kept = new ArrayList<>();
        kept.add(handlerArgs[0]);
        if (wrap) kept.add(handlerArgs[expected - 1]);
        handler.desc = Type.getMethodDescriptor(Type.getReturnType(handler.desc), kept.toArray(new Type[0]));
        handler.signature = wrap ? operationSignature(handler.signature, handlerArgs[0]) : null;
        handler.maxLocals = Math.max(0, handler.maxLocals - droppedSize);
        return true;
    }

    /** The wrap handler's new signature, keeping the operation's type argument, which MixinExtras may read; or null. */
    private static String operationSignature(String signature, Type receiver) {
        if (signature == null) return null;
        int start = signature.indexOf("L" + OPERATION + "<");
        int end = signature.indexOf(")", start);
        if (start < 0 || end < 0) return null;
        return "(" + receiver.getDescriptor() + signature.substring(start, end) + signature.substring(end);
    }

    /** The loads of the old arguments directly before a pass-through call, in order, or null when they are not there. */
    private static List<AbstractInsnNode> passThroughLoads(MethodInsnNode call, int[] dropped) {
        List<AbstractInsnNode> loads = new ArrayList<>();
        AbstractInsnNode insn = call.getPrevious();
        for (int i = dropped.length - 1; i >= 0; i--) {
            while (insn != null && insn.getOpcode() < 0) insn = insn.getPrevious();
            if (!(insn instanceof VarInsnNode var) || var.var != dropped[i]) return null;
            loads.add(0, insn);
            insn = insn.getPrevious();
        }
        return loads;
    }

    /**
     * Checks that {@code Operation.call} gets an array of the receiver and then the old arguments, each stored as
     * {@code dup, index, load, [box], aastore}, and adds the old arguments' stores to {@code removals}. Returns the
     * array size instruction, or null when the array is built any other way.
     */
    private static AbstractInsnNode operationArray(MethodInsnNode call, int receiver, int[] dropped,
            List<AbstractInsnNode> removals) {
        List<List<AbstractInsnNode>> stores = new ArrayList<>();
        AbstractInsnNode insn = call.getPrevious();
        while (insn != null && insn.getOpcode() == Opcodes.AASTORE) {
            List<AbstractInsnNode> store = new ArrayList<>();
            AbstractInsnNode cursor = insn;
            // Walk back over the store: aastore, an optional boxing call, the load, the index, dup.
            store.add(0, cursor);
            cursor = cursor.getPrevious();
            if (cursor instanceof MethodInsnNode box && box.getOpcode() == Opcodes.INVOKESTATIC && box.name.equals("valueOf")) {
                store.add(0, cursor);
                cursor = cursor.getPrevious();
            }
            if (!(cursor instanceof VarInsnNode)) return null;
            store.add(0, cursor);
            cursor = cursor.getPrevious();
            if (constant(cursor) < 0) return null;
            store.add(0, cursor);
            cursor = cursor.getPrevious();
            if (cursor == null || cursor.getOpcode() != Opcodes.DUP) return null;
            store.add(0, cursor);
            stores.add(0, store);
            insn = cursor.getPrevious();
        }
        if (!(insn instanceof TypeInsnNode array) || array.getOpcode() != Opcodes.ANEWARRAY
                || !array.desc.equals("java/lang/Object")) {
            return null;
        }
        AbstractInsnNode size = array.getPrevious();
        if (constant(size) != 1 + dropped.length || stores.size() != 1 + dropped.length) return null;
        for (int i = 0; i < stores.size(); i++) {
            List<AbstractInsnNode> store = stores.get(i);
            int slot = ((VarInsnNode) store.get(2)).var;
            if (constant(store.get(1)) != i || slot != (i == 0 ? receiver : dropped[i - 1])) return null;
            if (i > 0) removals.addAll(store);
        }
        return size;
    }

    /** The value of a small int constant instruction, or -1. */
    private static int constant(AbstractInsnNode insn) {
        if (insn == null) return -1;
        int opcode = insn.getOpcode();
        if (opcode >= Opcodes.ICONST_0 && opcode <= Opcodes.ICONST_5) return opcode - Opcodes.ICONST_0;
        if (insn instanceof org.objectweb.asm.tree.IntInsnNode push && opcode == Opcodes.BIPUSH) return push.operand;
        return -1;
    }

    private static boolean contains(int[] values, int value) {
        for (int v : values) if (v == value) return true;
        return false;
    }

    private static boolean regrowRedirectHandler(MethodNode handler, String owner, String name,
            String oldDesc, String newDesc) {
        if ((handler.access & Opcodes.ACC_STATIC) != 0
                || handler.visibleParameterAnnotations != null
                || handler.invisibleParameterAnnotations != null) {
            return false;
        }
        Type[] oldArgs = Type.getArgumentTypes(oldDesc);
        Type[] newArgs = Type.getArgumentTypes(newDesc);
        Type[] handlerArgs = Type.getArgumentTypes(handler.desc);
        if (handlerArgs.length != oldArgs.length + 1
                || !Arrays.equals(oldArgs, Arrays.copyOfRange(handlerArgs, 1, handlerArgs.length))
                || !Type.getReturnType(handler.desc).equals(Type.getReturnType(oldDesc))) {
            return false;
        }

        Type[] extras = Arrays.copyOfRange(newArgs, oldArgs.length, newArgs.length);
        int oldParamEnd = 1 + handlerArgs[0].getSize();
        for (Type arg : oldArgs) oldParamEnd += arg.getSize();
        int extraSize = 0;
        for (Type extra : extras) extraSize += extra.getSize();
        remapLocals(handler, Map.of(), oldParamEnd, extraSize);

        Type newReturn = Type.getReturnType(newDesc);
        boolean gainsResult = Type.getReturnType(oldDesc).getSort() == Type.VOID
                && newReturn.getSort() != Type.VOID;
        int resultSlot = handler.maxLocals + extraSize;
        for (AbstractInsnNode insn : handler.instructions.toArray()) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(owner)
                    && call.name.equals(name) && call.desc.equals(oldDesc)) {
                InsnList extraArgs = new InsnList();
                int slot = oldParamEnd;
                for (Type extra : extras) {
                    extraArgs.add(new VarInsnNode(extra.getOpcode(Opcodes.ILOAD), slot));
                    slot += extra.getSize();
                }
                handler.instructions.insertBefore(call, extraArgs);
                call.desc = newDesc;
                if (gainsResult) {
                    handler.instructions.insert(call,
                            new VarInsnNode(newReturn.getOpcode(Opcodes.ISTORE), resultSlot));
                }
            } else if (gainsResult && insn.getOpcode() == Opcodes.RETURN) {
                handler.instructions.insertBefore(insn,
                        new VarInsnNode(newReturn.getOpcode(Opcodes.ILOAD), resultSlot));
                handler.instructions.set(insn, new InsnNode(newReturn.getOpcode(Opcodes.IRETURN)));
            }
        }
        if (gainsResult) {
            // The result defaults to the type's zero value when the handler skips the call.
            InsnList init = new InsnList();
            init.add(new InsnNode(zeroConstant(newReturn)));
            init.add(new VarInsnNode(newReturn.getOpcode(Opcodes.ISTORE), resultSlot));
            handler.instructions.insert(init);
        }

        Type[] regrown = Arrays.copyOf(handlerArgs, handlerArgs.length + extras.length);
        System.arraycopy(extras, 0, regrown, handlerArgs.length, extras.length);
        handler.desc = Type.getMethodDescriptor(gainsResult ? newReturn : Type.getReturnType(oldDesc), regrown);
        handler.signature = null;
        handler.maxLocals = resultSlot + newReturn.getSize();
        return true;
    }

    private static int zeroConstant(Type type) {
        return switch (type.getSort()) {
            case Type.BOOLEAN, Type.BYTE, Type.CHAR, Type.SHORT, Type.INT -> Opcodes.ICONST_0;
            case Type.LONG -> Opcodes.LCONST_0;
            case Type.FLOAT -> Opcodes.FCONST_0;
            case Type.DOUBLE -> Opcodes.DCONST_0;
            default -> Opcodes.ACONST_NULL;
        };
    }

    // ---- refused return-value modifiers -------------------------------------------------

    /**
     * Removes each {@code @ModifyReturnValue} handler whose only target now returns another type.
     * MixinExtras refuses such a handler whatever it does, and in a config Retromod made optional
     * the refusal leaves the target half changed: a handler with {@code @Local} parameters is already
     * merged without them, so the target class fails verification when it loads (26.3's
     * {@code VillagerType.byBiome} now returns a key). Removing it lets the mixin's other members apply.
     */
    private int dropRefusedReturnModifiers(ClassNode classNode, String target) {
        int dropped = 0;
        for (java.util.Iterator<MethodNode> methods = classNode.methods.iterator(); methods.hasNext(); ) {
            MethodNode handler = methods.next();
            AnnotationNode modifier = annotation(handler, MODIFY_RETURN_VALUE_DESC);
            if (modifier == null || Boolean.FALSE.equals(value(modifier, "remap")) || mayCoerce(handler)) {
                continue;
            }
            FuzzyMethodResolver.MethodInfo live = soleLiveTarget(modifier, target);
            if (live == null) continue;
            // The handler returns, and takes first, exactly the type the target returns.
            Type liveReturn = Type.getReturnType(live.descriptor());
            if (liveReturn.equals(Type.getReturnType(handler.desc)) || isCalledIn(classNode, handler)) continue;
            methods.remove();
            dropped++;
            // INFO, not a detail line: the mod loses what this handler did to the value.
            LOGGER.info("Removed the Mixin handler {}.{} because its target {}.{} now returns {}, which Mixin refuses. "
                    + "The mod no longer changes that value.", classNode.name.replace('/', '.'), handler.name,
                    target.replace('/', '.'), live.name(), liveReturn.getClassName());
        }
        return dropped;
    }

    private static final String MODIFY_VARIABLE_DESC = "Lorg/spongepowered/asm/mixin/injection/ModifyVariable;";

    /** Removes a {@code @ModifyVariable} at {@code STORE} that picks by type a local whose slot the host reuses unnamed. */
    private int dropSlotSharingStoreModifiers(ClassNode classNode, String target) {
        ClassNode hostClass = null;
        int dropped = 0;
        for (java.util.Iterator<MethodNode> methods = classNode.methods.iterator(); methods.hasNext(); ) {
            MethodNode handler = methods.next();
            AnnotationNode modifier = annotation(handler, MODIFY_VARIABLE_DESC);
            Type[] args = Type.getArgumentTypes(handler.desc);
            if (modifier == null || !picksStoreByTypeOnly(modifier) || args.length == 0
                    || args[0].getSort() != Type.OBJECT || isCalledIn(classNode, handler)) {
                continue;
            }
            FuzzyMethodResolver.MethodInfo live = declaredTarget(soleSelector(modifier), target);
            if (live == null) continue;
            if (hostClass == null) hostClass = com.retromod.core.ClassResourceInspector.readWithLocals(target);
            if (hostClass == null) return dropped;
            // Mixin takes the type of a store the local variable table does not name from an earlier use of its slot,
            // hands the handler that value, and the target fails verification (Gravity Changer's FireworkRocketMixin).
            MethodNode hostMethod = findMethod(hostClass, live.name(), live.descriptor());
            if (hostMethod == null || !sharesSlotWithAnotherType(hostMethod, args[0].getInternalName())) continue;
            methods.remove();
            dropped++;
            LOGGER.info("Removed the Mixin handler {}.{} because {}.{} keeps another value in the same local as its {}, "
                    + "and Mixin would hand it that value. The mod no longer changes that local.",
                    classNode.name.replace('/', '.'), handler.name, target.replace('/', '.'), hostMethod.name,
                    args[0].getClassName());
        }
        return dropped;
    }

    /** Whether the modifier targets {@code STORE} points and names its local by neither index, name nor argument. */
    private static boolean picksStoreByTypeOnly(AnnotationNode modifier) {
        if (value(modifier, "index") != null || value(modifier, "name") != null
                || Boolean.TRUE.equals(value(modifier, "argsOnly"))) {
            return false;
        }
        Object at = value(modifier, "at");
        AnnotationNode point = at instanceof AnnotationNode single ? single
                : at instanceof List<?> list && list.size() == 1 && list.get(0) instanceof AnnotationNode only ? only : null;
        return point != null && "STORE".equals(value(point, "value"));
    }

    /** Whether a slot that received a {@code type} value later receives, unnamed, a reference of an unrelated type. */
    private boolean sharesSlotWithAnotherType(MethodNode method, String type) {
        // Mixin types an unnamed store from the slot's earlier entry, so only a store after one of the handler's type misleads it.
        Set<Integer> heldType = new java.util.HashSet<>();
        for (AbstractInsnNode insn : method.instructions) {
            if (insn.getOpcode() != Opcodes.ASTORE) continue;
            String storedType = producedType(insn.getPrevious());
            if (storedType == null) continue;
            int slot = ((VarInsnNode) insn).var;
            if (storedType.equals(type)) {
                heldType.add(slot);
            } else if (heldType.contains(slot) && !namedAfter(method, insn, slot) && !host.isSubtypeOf(storedType, type)) {
                return true;
            }
        }
        return false;
    }

    /** Whether the local variable table names {@code slot} at the instruction that follows {@code store}. */
    private static boolean namedAfter(MethodNode method, AbstractInsnNode store, int slot) {
        if (method.localVariables == null) return false;
        AbstractInsnNode next = store.getNext();
        while (next != null && next.getOpcode() < 0) next = next.getNext();
        if (next == null) return false;
        int at = method.instructions.indexOf(next);
        for (LocalVariableNode local : method.localVariables) {
            if (local.index == slot && method.instructions.indexOf(local.start) <= at
                    && at < method.instructions.indexOf(local.end)) {
                return true;
            }
        }
        return false;
    }

    /** The reference type the instruction leaves on the stack when that is plain from the instruction itself. */
    private static String producedType(AbstractInsnNode insn) {
        Type produced = null;
        if (insn instanceof MethodInsnNode call) produced = Type.getReturnType(call.desc);
        else if (insn instanceof FieldInsnNode field && (insn.getOpcode() == Opcodes.GETFIELD
                || insn.getOpcode() == Opcodes.GETSTATIC)) produced = Type.getType(field.desc);
        else if (insn instanceof TypeInsnNode cast && insn.getOpcode() == Opcodes.CHECKCAST) {
            produced = Type.getObjectType(cast.desc);
        }
        return produced != null && produced.getSort() == Type.OBJECT ? produced.getInternalName() : null;
    }

    /**
     * Removes each {@code @Inject} handler written for a void target that may cancel, when its only
     * target now returns an object. Mixin refuses its {@code CallbackInfo}, and that refusal can drop
     * or half apply the whole mixin; retyping it would make a cancel() return null to the target's callers.
     */
    private int dropCancellingHandlersOnObjectResults(ClassNode classNode, String target) {
        int dropped = 0;
        for (java.util.Iterator<MethodNode> methods = classNode.methods.iterator(); methods.hasNext(); ) {
            MethodNode handler = methods.next();
            AnnotationNode inject = retypableInject(handler);
            if (inject == null) continue;
            FuzzyMethodResolver.MethodInfo live = soleLiveTarget(inject, target);
            if (live == null) continue;
            Type liveReturn = Type.getReturnType(live.descriptor());
            if (liveReturn.getSort() != Type.OBJECT && liveReturn.getSort() != Type.ARRAY) continue;
            Type[] args = Type.getArgumentTypes(handler.desc);
            int index = callbackIndex(args);
            int callback = slots(args, (handler.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1)[index];
            if (!args[index].getInternalName().equals(CALLBACK_INFO) || !mayCancel(handler, callback)
                    || isCalledIn(classNode, handler)) {
                continue;
            }
            methods.remove();
            dropped++;
            // INFO, not a detail line: the mod loses what this handler did.
            LOGGER.info("Removed the Mixin handler {}.{} because its target {}.{} now returns {} and the handler "
                    + "may cancel it, which Mixin refuses. The mod no longer runs that handler.",
                    classNode.name.replace('/', '.'), handler.name, target.replace('/', '.'), live.name(),
                    liveReturn.getClassName());
        }
        return dropped;
    }

    /** Removes an instance {@code @Inject} handler that reads {@code this} when its target became static. */
    private int dropInstanceHandlersOnStaticTargets(ClassNode classNode, String target) {
        int dropped = 0;
        for (java.util.Iterator<MethodNode> methods = classNode.methods.iterator(); methods.hasNext(); ) {
            MethodNode handler = methods.next();
            AnnotationNode inject = annotation(handler, INJECT_DESC);
            if (inject == null || (handler.access & Opcodes.ACC_STATIC) != 0 || isCalledIn(classNode, handler)) continue;
            // Mixin refuses the handler and with it the whole mixin; one that never reads this was made static above.
            FuzzyMethodResolver.MethodInfo live = declaredTarget(soleSelector(inject), target);
            if (live == null || (live.access() & Opcodes.ACC_STATIC) == 0 || !readsSlot(handler, 0)) continue;
            methods.remove();
            dropped++;
            LOGGER.info("Removed the Mixin handler {}.{} because its target {}.{} is now static and the handler reads "
                    + "the instance, which Mixin refuses. The mod no longer runs that handler.",
                    classNode.name.replace('/', '.'), handler.name, target.replace('/', '.'), live.name());
        }
        return dropped;
    }

    /** The one method of the target a selector, bare or qualified by the target, names; null for none or several. */
    private FuzzyMethodResolver.MethodInfo declaredTarget(String selector, String target) {
        if (selector == null) return null;
        String qualifier = "L" + target + ";";
        String member = selector.startsWith(qualifier) ? selector.substring(qualifier.length()) : selector;
        int paren = member.indexOf('(');
        String name = paren < 0 ? member : member.substring(0, paren);
        String desc = paren < 0 ? null : member.substring(paren);
        if (name.isEmpty() || name.contains(";") || name.contains("*") || name.startsWith("<")) return null;
        FuzzyMethodResolver.MethodInfo found = null;
        for (FuzzyMethodResolver.MethodInfo method : host.getDeclaredMethods(target)) {
            if (!method.name().equals(name) || (desc != null && !method.descriptor().equals(desc))) continue;
            if (found != null) return null;
            found = method;
        }
        return found;
    }

    /** Whether {@code @Coerce} on the handler or a parameter lets Mixin accept a related type. */
    private static boolean mayCoerce(MethodNode handler) {
        if (hasAnnotation(handler.visibleAnnotations, handler.invisibleAnnotations, COERCE_DESC)) return true;
        for (List<AnnotationNode>[] parameters : Arrays.asList(handler.visibleParameterAnnotations,
                handler.invisibleParameterAnnotations)) {
            if (parameters == null) continue;
            for (List<AnnotationNode> annotations : parameters) {
                if (hasAnnotation(annotations, null, COERCE_DESC)) return true;
            }
        }
        return false;
    }

    /**
     * Whether a static handler may become an instance method: only a private one that nothing in the mixin calls or
     * names through a method handle, since such a use keeps its static form.
     */
    private static boolean mayBecomeInstance(ClassNode classNode, MethodNode handler) {
        if ((handler.access & Opcodes.ACC_STATIC) == 0) return true;
        if ((handler.access & Opcodes.ACC_PRIVATE) == 0 || isCalledIn(classNode, handler)) return false;
        for (MethodNode method : classNode.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof InvokeDynamicInsnNode indy && namesHandler(classNode, handler, indy)) return false;
                if (insn instanceof LdcInsnNode ldc && ldc.cst instanceof Handle handle && isHandler(classNode, handler, handle)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean namesHandler(ClassNode classNode, MethodNode handler, InvokeDynamicInsnNode indy) {
        if (isHandler(classNode, handler, indy.bsm)) return true;
        for (Object argument : indy.bsmArgs) {
            if (argument instanceof Handle handle && isHandler(classNode, handler, handle)) return true;
        }
        return false;
    }

    private static boolean isHandler(ClassNode classNode, MethodNode handler, Handle handle) {
        return handle.getOwner().equals(classNode.name) && handle.getName().equals(handler.name)
                && handle.getDesc().equals(handler.desc);
    }

    private static boolean isCalledIn(ClassNode classNode, MethodNode handler) {
        for (MethodNode method : classNode.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call && call.owner.equals(classNode.name)
                        && call.name.equals(handler.name) && call.desc.equals(handler.desc)) {
                    return true;
                }
            }
        }
        return false;
    }

    // ---- @Inject handler layout ------------------------------------------------------------

    /**
     * Retypes one {@code @Inject} handler to its live target's layout when the handler provably
     * does not depend on the parts that changed.
     */
    private boolean repairInjectHandler(MethodNode handler, String target, boolean mayBecomeInstance,
            Map<MethodNode, MethodNode> woken) {
        AnnotationNode inject = retypableInject(handler);
        if (inject == null) return false;
        // A constructor can gain parameters too, as Inventory(Player) did in 1.21.5, so only here may it be the target.
        FuzzyMethodResolver.MethodInfo live = soleLiveTarget(inject, target, true);
        if (live != null) {
            InjectPlan plan = planInject(handler, live, mayBecomeInstance);
            if (plan == null || !plan.changesHandler()) return false;
            noteWakeUp(handler, plan, woken);
            applyInject(handler, inject, plan, false);
            return true;
        }
        // On an overloaded name, the handler's captured arguments must fit exactly one overload, or Mixin's own pick unchanged.
        List<FuzzyMethodResolver.MethodInfo> overloads = overloads(inject, target);
        InjectPlan only = null;
        for (FuzzyMethodResolver.MethodInfo overload : overloads) {
            InjectPlan plan = planInject(handler, overload, mayBecomeInstance);
            if (plan == null || !plan.keepsCaptures()) continue;
            if (only != null) {
                only = mixinPickWithSameArguments(handler, inject, overloads, mayBecomeInstance);
                break;
            }
            only = plan;
        }
        // A handler that already fits the overload Mixin picks for a bare name needs nothing.
        if (only == null || (!only.changesHandler() && only.live().equals(overloads.get(0)))) return false;
        noteWakeUp(handler, only, woken);
        applyInject(handler, inject, only, true);
        return true;
    }

    /** The plan for the overload Mixin picks for a bare name, when it takes exactly the arguments the handler captured; else null. */
    private InjectPlan mixinPickWithSameArguments(MethodNode handler, AnnotationNode inject,
            List<FuzzyMethodResolver.MethodInfo> overloads, boolean mayBecomeInstance) {
        // Only a bare name is Mixin's own pick; a stale descriptor matches no overload, so choosing one would be a guess.
        if (soleSelector(inject).indexOf('(') >= 0) return null;
        // Mixin takes the first declared overload for a bare name. When another also fits by an inserted argument, as
        // 26.3's setPosToBed(double, BlockPos) does beside setPosToBed(BlockPos), the unchanged argument list decides.
        FuzzyMethodResolver.MethodInfo first = overloads.get(0);
        Type[] handlerArgs = Type.getArgumentTypes(handler.desc);
        Type[] captures = Arrays.copyOf(handlerArgs, callbackIndex(handlerArgs));
        if (!Arrays.equals(captures, Type.getArgumentTypes(first.descriptor()))) return null;
        InjectPlan plan = planInject(handler, first, mayBecomeInstance);
        return plan != null && plan.keepsCaptures() ? plan : null;
    }

    /** Keeps a copy of a handler that is not private and becomes static, which wakes its mixin. */
    private static void noteWakeUp(MethodNode handler, InjectPlan plan, Map<MethodNode, MethodNode> woken) {
        // Made private and static, it stops keeping Mixin from the whole mixin. A handler that was private already woke
        // its mixin unchecked in earlier builds, and that stays as it was.
        if (!plan.makeStatic() || (handler.access & Opcodes.ACC_PRIVATE) != 0) return;
        MethodNode copy = new MethodNode(Opcodes.ASM9, handler.access, handler.name, handler.desc, handler.signature,
                handler.exceptions == null ? null : handler.exceptions.toArray(new String[0]));
        handler.accept(copy);
        woken.put(handler, copy);
    }

    /** Puts back the woken handlers when a sibling would not apply or the mixin's code would not link; returns how many. */
    private int keepUnlinkedWakeUps(ClassNode classNode, String target, Map<MethodNode, MethodNode> woken) {
        if (woken.isEmpty()) return 0;
        String reason = MixinStaticTargetHandlers.staleSibling(classNode, host, target, woken.keySet(), Set.of());
        if (reason == null) {
            String missing = new MixinLinkCheck(host, classRedirects, jarClasses, libraries).firstMissing(classNode, null);
            if (missing != null) reason = "its code needs " + missing + ", which this host lacks";
        }
        if (reason == null) return 0;
        // As they were before the retype, the handlers keep Mixin from applying the mixin, as before.
        int restored = 0;
        for (Map.Entry<MethodNode, MethodNode> entry : woken.entrySet()) {
            int index = classNode.methods.indexOf(entry.getKey());
            if (index < 0) continue;
            classNode.methods.set(index, entry.getValue());
            restored++;
        }
        LOGGER.debug(RetromodLog.DETAIL, "Left the handlers of the Mixin {} that its static target refuses as they were, "
                + "so Mixin still skips it on this host: {}", classNode.name, reason);
        return restored;
    }

    /** How a handler is retyped to {@code live}: its new descriptor and where each parameter slot moves. */
    private record InjectPlan(FuzzyMethodResolver.MethodInfo live, String newDesc, boolean keepsCaptures,
            boolean makeStatic, boolean makeInstance, boolean callbackRetyped, Type liveCallback, Map<Integer, Integer> slotMap,
            int oldParamEnd, int newParamEnd, int callbackSlot, boolean changesHandler,
            int oldCallback, int newCallback, int sugarCount, int newCount) {}

    /** The retyping of {@code handler} to {@code live}, or {@code null} when the handler depends on what changed. */
    private InjectPlan planInject(MethodNode handler, FuzzyMethodResolver.MethodInfo live, boolean mayBecomeInstance) {
        Type[] handlerArgs = Type.getArgumentTypes(handler.desc);
        int callback = callbackIndex(handlerArgs);
        // Sugar parameters after the callback are filled by MixinExtras from the target, so they stay as they are.
        Type[] sugar = Arrays.copyOfRange(handlerArgs, callback + 1, handlerArgs.length);

        boolean handlerStatic = (handler.access & Opcodes.ACC_STATIC) != 0;
        boolean targetStatic = (live.access() & Opcodes.ACC_STATIC) != 0;
        // A static handler has no this to read, so it follows a target that stopped being static.
        boolean makeInstance = handlerStatic && !targetStatic;
        if (makeInstance && !mayBecomeInstance) return null;
        boolean makeStatic = targetStatic && !handlerStatic;
        if (makeStatic && readsSlot(handler, 0)) return null;

        Type[] liveArgs = Type.getArgumentTypes(live.descriptor());
        Type liveReturn = Type.getReturnType(live.descriptor());
        Type liveCallback = callbackFor(liveReturn);
        Type[] captures = Arrays.copyOf(handlerArgs, callback);

        int base = handlerStatic ? 0 : 1;
        int[] oldSlots = slots(handlerArgs, base);
        int[] captureMap = alignCaptures(captures, liveArgs);
        boolean inserted = captureMap != null;
        if (captureMap == null) captureMap = alignedPrefix(captures, liveArgs);
        boolean[] narrowed = new boolean[captures.length];
        if (captureMap == null) captureMap = alignRetyped(captures, liveArgs, handler, oldSlots, narrowed);
        int kept = captureMap == null ? 0 : captureMap.length;
        boolean callbackRetyped = !handlerArgs[callback].equals(liveCallback);
        // Without a pure insertion, a read capture whose type another old capture shares may now be that one's argument.
        if (!inserted) {
            for (int i = 0; i < kept; i++) {
                if (readsSlot(handler, oldSlots[i]) && count(captures, captures[i]) > 1) return null;
            }
        }
        // MixinExtras counts the target's parameters among its locals, so a @Local could bind to a changed one.
        if (localMeetsChangedParameter(handler, callback, sugar, captures, liveArgs)) return null;
        // Captures past the kept prefix are dropped, so the handler must never read them.
        for (int i = kept; i < captures.length; i++) {
            if (readsSlot(handler, oldSlots[i])) return null;
        }
        // A capture that also fits a later argument could mean either, so the handler must not read it. A narrowed
        // capture is placed by position, and no other capture or old type fits its argument, so it means one argument.
        if (kept > 0 && !anyTrue(narrowed)) {
            int[] latest = alignCapturesFromRight(Arrays.copyOf(captures, kept), liveArgs);
            for (int i = 0; i < kept; i++) {
                if (latest[i] != captureMap[i] && readsSlot(handler, oldSlots[i])) return null;
            }
        }
        // A read callback can become returnable, a subtype, unless a cancel() would make the target
        // return null for an object result. It cannot lose its return value.
        if (callbackRetyped && readsSlot(handler, oldSlots[callback])) {
            boolean gainsReturn = liveCallback.getInternalName().equals(CALLBACK_INFO_RETURNABLE);
            boolean nullOnCancel = liveReturn.getSort() == Type.OBJECT || liveReturn.getSort() == Type.ARRAY;
            if (!gainsReturn || (nullOnCancel && mayCancel(handler, oldSlots[callback]))) return null;
        }

        // Mixin accepts every target argument or the callback alone, never a prefix. Kept captures
        // bring the whole list when the handler reads one or they already end at the last argument.
        boolean keepCaptures = kept > 0
                && (readsAnySlot(handler, oldSlots, kept) || captureMap[kept - 1] == liveArgs.length - 1);
        List<Type> newArgs = new ArrayList<>();
        if (keepCaptures) newArgs.addAll(Arrays.asList(liveArgs));
        newArgs.add(liveCallback);
        int newCallback = newArgs.size() - 1;
        newArgs.addAll(Arrays.asList(sugar));
        Type[] newTypes = newArgs.toArray(new Type[0]);
        String newDesc = Type.getMethodDescriptor(Type.VOID_TYPE, newTypes);
        int newBase = targetStatic ? 0 : 1;
        int[] newSlots = slots(newTypes, newBase);

        Map<Integer, Integer> slotMap = new LinkedHashMap<>();
        if (!handlerStatic && !makeStatic) slotMap.put(0, 0);
        if (keepCaptures) {
            // A retyped capture is never read, so its slot gets no new home and its old debug entry goes.
            for (int i = 0; i < captureMap.length; i++) {
                if (captures[i].equals(liveArgs[captureMap[i]]) || narrowed[i]) slotMap.put(oldSlots[i], newSlots[captureMap[i]]);
            }
        }
        slotMap.put(oldSlots[callback], newSlots[newCallback]);
        for (int i = 0; i < sugar.length; i++) slotMap.put(oldSlots[callback + 1 + i], newSlots[newCallback + 1 + i]);
        int oldParamEnd = parameterEnd(handlerArgs, oldSlots);
        int newParamEnd = parameterEnd(newTypes, newSlots);
        // Any other parameter slot the code names, such as the second half of a long, has no new home.
        if (namesUnmappedSlot(handler, slotMap, oldParamEnd)) return null;
        boolean changes = !newDesc.equals(handler.desc) || makeStatic || makeInstance;
        // MixinExtras reads a LocalRef's type argument from the Signature a retype drops, and a set
        // @Local index points at a slot the host's parameters may have moved.
        if (changes && (hasGenericRef(sugar) || localIndexMayMove(handler, callback, sugar, captures, liveArgs, makeStatic || makeInstance))) {
            return null;
        }
        return new InjectPlan(live, newDesc, keepCaptures, makeStatic, makeInstance, callbackRetyped, liveCallback, slotMap,
                oldParamEnd, newParamEnd, newSlots[newCallback], changes, callback, newCallback, sugar.length,
                newTypes.length);
    }

    /** Retypes the handler as planned; {@code pinOverload} names the chosen overload in the selector. */
    private static void applyInject(MethodNode handler, AnnotationNode inject, InjectPlan plan, boolean pinOverload) {
        remapLocals(handler, plan.slotMap(), plan.oldParamEnd(), plan.newParamEnd() - plan.oldParamEnd());
        // The callback's local entry names its new type, as the descriptor does.
        if (plan.callbackRetyped() && handler.localVariables != null) {
            for (LocalVariableNode local : handler.localVariables) {
                if (local.index == plan.callbackSlot()) {
                    local.desc = plan.liveCallback().getDescriptor();
                    local.signature = null;
                }
            }
        }
        moveSugarAnnotations(handler, plan);
        handler.desc = plan.newDesc();
        handler.signature = null;
        // The optional MethodParameters attribute still lists the old parameters.
        handler.parameters = null;
        if (pinOverload) {
            List<Object> selectors = new ArrayList<>((List<?>) value(inject, "method"));
            selectors.set(0, plan.live().name() + plan.live().descriptor());
            put(inject, "method", selectors);
        } else {
            bareSelector(inject, plan.live());
        }
        if (plan.makeStatic()) handler.access = MixinStaticTargetHandlers.privateStatic(handler.access);
        if (plan.makeInstance()) handler.access &= ~Opcodes.ACC_STATIC;
        handler.maxLocals = Math.max(0, handler.maxLocals + plan.newParamEnd() - plan.oldParamEnd());
    }

    /** The host overloads a lone selector names, when its name is declared more than once. */
    private List<FuzzyMethodResolver.MethodInfo> overloads(AnnotationNode inject, String target) {
        String selector = soleSelector(inject);
        if (selector == null) return List.of();
        int paren = selector.indexOf('(');
        String name = paren < 0 ? selector : selector.substring(0, paren);
        if (name.isEmpty() || name.contains(";") || name.contains("*") || name.startsWith("<")) return List.of();
        if (paren >= 0 && !namesOnlyHostTypes(selector.substring(paren))) return List.of();
        // A selector naming an overload the host still declares is already exact.
        String desc = paren < 0 ? null : selector.substring(paren);
        if (desc != null && host.getDeclaredMethods(target).stream()
                .anyMatch(method -> method.name().equals(name) && method.descriptor().equals(desc))) {
            return List.of();
        }
        Map<String, FuzzyMethodResolver.MethodInfo> found = new LinkedHashMap<>();
        for (FuzzyMethodResolver.MethodInfo method : host.getDeclaredMethods(target)) {
            if (method.name().equals(name)) found.putIfAbsent(method.descriptor(), method);
        }
        return found.size() > 1 ? List.copyOf(found.values()) : List.of();
    }

    /**
     * The {@code @Inject} of a handler this repair may retype, or {@code null}: no locals capture or
     * slice, no parameter annotations up to the callback, and only MixinExtras sugar after it. The
     * refmap repair applies the same rule, so both sides decline alike.
     */
    static AnnotationNode retypableInject(MethodNode handler) {
        AnnotationNode inject = annotation(handler, INJECT_DESC);
        if (inject == null || Boolean.FALSE.equals(value(inject, "remap"))
                || value(inject, "locals") != null || value(inject, "slice") != null
                || atPoints(inject).isEmpty()) {
            return null;
        }
        Type[] handlerArgs = Type.getArgumentTypes(handler.desc);
        int callback = callbackIndex(handlerArgs);
        return callback >= 0 && onlySugarFollows(handler, callback, handlerArgs.length) ? inject : null;
    }

    /** Whether no parameter up to the callback is annotated and each one after it carries only MixinExtras sugar. */
    private static boolean onlySugarFollows(MethodNode handler, int callback, int count) {
        // An annotable count other than the descriptor's shifts the annotation indexes, so it is not read.
        if (!coversEveryParameter(handler.visibleAnnotableParameterCount, count)
                || !coversEveryParameter(handler.invisibleAnnotableParameterCount, count)) {
            return false;
        }
        for (int i = 0; i < count; i++) {
            List<AnnotationNode> annotations = parameterAnnotations(handler, i);
            boolean sugarOnly = isSugarParameter(handler, i)
                    && annotations.stream().allMatch(a -> a.desc.startsWith(SUGAR_PREFIX));
            if (i <= callback ? !annotations.isEmpty() : !sugarOnly) return false;
        }
        return true;
    }

    private static boolean coversEveryParameter(int annotableCount, int count) {
        return annotableCount == 0 || annotableCount == count;
    }

    private static List<AnnotationNode> parameterAnnotations(MethodNode handler, int index) {
        List<AnnotationNode> all = new ArrayList<>();
        for (List<AnnotationNode>[] lists : Arrays.asList(handler.visibleParameterAnnotations,
                handler.invisibleParameterAnnotations)) {
            if (lists != null && index < lists.length && lists[index] != null) all.addAll(lists[index]);
        }
        return all;
    }

    /**
     * Whether a {@code @Local} sugar parameter has a type whose count among the target's parameters
     * changed, where MixinExtras could now bind it to a parameter instead of the local it meant.
     */
    private static boolean localMeetsChangedParameter(MethodNode handler, int callback, Type[] sugar,
            Type[] captures, Type[] liveArgs) {
        List<Type> changed = changedParameterTypes(captures, liveArgs);
        if (changed.isEmpty()) return false;
        for (int i = 0; i < sugar.length; i++) {
            if (!parameterAnnotations(handler, callback + 1 + i).stream().anyMatch(a -> LOCAL_DESC.equals(a.desc))) {
                continue;
            }
            // The generic LocalRef hides the local's type, so any change may reach it; a typed one names it.
            Type local = localType(sugar[i]);
            if (local == null || changed.contains(local)) return true;
        }
        return false;
    }

    /** The type a @Local parameter captures, or {@code null} for the generic LocalRef, whose type is not in the descriptor. */
    static Type localType(Type parameter) {
        if (parameter.getSort() != Type.OBJECT || !parameter.getInternalName().startsWith(REF_PACKAGE)) return parameter;
        return switch (parameter.getInternalName().substring(REF_PACKAGE.length())) {
            case "LocalBooleanRef" -> Type.BOOLEAN_TYPE;
            case "LocalByteRef" -> Type.BYTE_TYPE;
            case "LocalCharRef" -> Type.CHAR_TYPE;
            case "LocalShortRef" -> Type.SHORT_TYPE;
            case "LocalIntRef" -> Type.INT_TYPE;
            case "LocalLongRef" -> Type.LONG_TYPE;
            case "LocalFloatRef" -> Type.FLOAT_TYPE;
            case "LocalDoubleRef" -> Type.DOUBLE_TYPE;
            default -> null;
        };
    }

    private static boolean hasGenericRef(Type[] sugar) {
        for (Type type : sugar) {
            if (type.getSort() == Type.OBJECT && type.getInternalName().equals(GENERIC_REF)) return true;
        }
        return false;
    }

    /** Whether a {@code @Local(index = ...)} may name another slot, because the target's parameters take a different number of slots. */
    private static boolean localIndexMayMove(MethodNode handler, int callback, Type[] sugar, Type[] captures,
            Type[] liveArgs, boolean staticChanged) {
        // Without captures the handler never said what the old parameters were, and a target that became
        // static or stopped being static lost or gained its this slot, which moves every local by one.
        boolean slotsChanged = captures.length == 0 || slotCount(captures) != slotCount(liveArgs) || staticChanged;
        if (!slotsChanged) return false;
        for (int i = 0; i < sugar.length; i++) {
            for (AnnotationNode annotation : parameterAnnotations(handler, callback + 1 + i)) {
                if (LOCAL_DESC.equals(annotation.desc) && value(annotation, "index") != null) return true;
            }
        }
        return false;
    }

    private static int slotCount(Type[] types) {
        int slots = 0;
        for (Type type : types) slots += type.getSize();
        return slots;
    }

    /** The types whose count differs between the handler's captures and the target's parameters. */
    private static List<Type> changedParameterTypes(Type[] captures, Type[] liveArgs) {
        List<Type> changed = new ArrayList<>();
        for (Type type : concat(captures, liveArgs)) {
            if (count(captures, type) != count(liveArgs, type) && !changed.contains(type)) changed.add(type);
        }
        return changed;
    }

    private static Type[] concat(Type[] first, Type[] second) {
        Type[] all = Arrays.copyOf(first, first.length + second.length);
        System.arraycopy(second, 0, all, first.length, second.length);
        return all;
    }

    private static int count(Type[] types, Type type) {
        int count = 0;
        for (Type each : types) if (each.equals(type)) count++;
        return count;
    }

    /** Moves the sugar annotations to the parameters' new indexes; nothing up to the callback has any. */
    private static void moveSugarAnnotations(MethodNode handler, InjectPlan plan) {
        handler.visibleParameterAnnotations = movedAnnotations(handler.visibleParameterAnnotations, plan);
        handler.invisibleParameterAnnotations = movedAnnotations(handler.invisibleParameterAnnotations, plan);
        // Zero lets the writer count the new descriptor's parameters.
        handler.visibleAnnotableParameterCount = 0;
        handler.invisibleAnnotableParameterCount = 0;
    }

    @SuppressWarnings("unchecked")
    private static List<AnnotationNode>[] movedAnnotations(List<AnnotationNode>[] old, InjectPlan plan) {
        if (old == null) return null;
        List<AnnotationNode>[] moved = (List<AnnotationNode>[]) new List<?>[plan.newCount()];
        for (int i = 0; i < plan.sugarCount(); i++) moved[plan.newCallback() + 1 + i] = old[plan.oldCallback() + 1 + i];
        return moved;
    }

    /** The first local slot after the parameters. */
    private static int parameterEnd(Type[] args, int[] slots) {
        return args.length == 0 ? 0 : slots[args.length - 1] + args[args.length - 1].getSize();
    }

    // ---- refused sugar handlers -----------------------------------------------------------

    /**
     * Removes each {@code @Inject} handler with MixinExtras sugar parameters whose only target refuses
     * its layout. MixinExtras strips the sugar before Mixin checks the layout, and in a config Retromod
     * made optional the refusal keeps the merged handler, which then reads parameters it no longer has.
     */
    private int dropRefusedSugarInjects(ClassNode classNode, String target) {
        // A vanilla jar cannot speak for a method Forge or NeoForge patched, so only the right index removes.
        if (!indexMatchesTargetLoader()) return 0;
        int dropped = 0;
        for (java.util.Iterator<MethodNode> methods = classNode.methods.iterator(); methods.hasNext(); ) {
            MethodNode handler = methods.next();
            AnnotationNode inject = annotation(handler, INJECT_DESC);
            if (inject == null || Boolean.FALSE.equals(value(inject, "remap"))
                    || value(inject, "locals") != null || mayCoerce(handler)) {
                continue;
            }
            Type[] args = Type.getArgumentTypes(handler.desc);
            int callback = callbackIndex(args);
            if (callback < 0 || callback == args.length - 1 || !onlySugarFollows(handler, callback, args.length)) {
                continue;
            }
            FuzzyMethodResolver.MethodInfo live = soleLiveTarget(inject, target);
            boolean isStatic = (handler.access & Opcodes.ACC_STATIC) != 0;
            if (live == null || MixinRefmapTargetRepair.fits(checkedArguments(handler), isStatic, live)
                    || isCalledIn(classNode, handler)) {
                continue;
            }
            methods.remove();
            dropped++;
            // INFO, not a detail line: the mod loses what this handler did.
            LOGGER.info("Removed the Mixin handler {}.{} because its target {}.{} now takes ({}), which Mixin "
                    + "refuses. The mod no longer runs that handler.", classNode.name.replace('/', '.'),
                    handler.name, target.replace('/', '.'), live.name(), readableArguments(live.descriptor()));
        }
        return dropped;
    }

    /**
     * Whether the index shows the classes the mod will run against: the running game's, a vanilla
     * jar for Fabric and Quilt, or for Forge and NeoForge a client their patches went into.
     */
    private boolean indexMatchesTargetLoader() {
        if (!McReflect.isNeoForge() && !McReflect.isForge() && !McReflect.isForgeTarget()) return true;
        // Both loaders patch Item to implement their own extension interface; a vanilla jar lacks it.
        for (String type : host.directSupertypes(ITEM)) {
            if (type.startsWith("net/neoforged/") || type.startsWith("net/minecraftforge/")) return true;
        }
        return false;
    }

    private static String readableArguments(String descriptor) {
        List<String> names = new ArrayList<>();
        for (Type type : Type.getArgumentTypes(descriptor)) names.add(type.getClassName());
        return String.join(", ", names);
    }

    /** The one selector of {@code inject}, or {@code null} when it has several or none. */
    static String soleSelector(AnnotationNode inject) {
        return value(inject, "method") instanceof List<?> list && list.size() == 1
                && list.get(0) instanceof String selector ? selector : null;
    }

    /**
     * Maps each captured parameter to its earliest live index when the live parameters are the
     * captured ones with others inserted, in order. Returns {@code null} when they cannot be aligned.
     */
    private static int[] alignCaptures(Type[] captures, Type[] liveArgs) {
        int[] map = new int[captures.length];
        int live = 0;
        for (int i = 0; i < captures.length; i++) {
            while (live < liveArgs.length && !liveArgs[live].equals(captures[i])) live++;
            if (live == liveArgs.length) return null;
            map[i] = live++;
        }
        return map;
    }

    /**
     * The same alignment taken from the right, so each capture gets its latest live index. A
     * capture whose two indexes differ could be either argument: old {@code foo(BlockPos)} against
     * a host {@code foo(BlockPos, BlockPos)}. Callers pass captures that align from the left.
     */
    private static int[] alignCapturesFromRight(Type[] captures, Type[] liveArgs) {
        int[] map = new int[captures.length];
        int live = liveArgs.length - 1;
        for (int i = captures.length - 1; i >= 0; i--) {
            while (live >= 0 && !liveArgs[live].equals(captures[i])) live--;
            map[i] = live--;
        }
        return map;
    }

    /**
     * The alignment of the longest leading run of captures, when only trailing captures fail to
     * align. 26.2 dropped {@code LevelRenderer.render}'s last parameter, and a handler that
     * captured every argument still reads the leading ones (#251, Immersive Vehicles). Returns
     * {@code null} when no leading capture aligns.
     *
     * <p>Types alone cannot say which parameter the host removed. When a dropped capture shares a
     * type with a kept one, the host may have removed the earlier one, and the kept capture would
     * then bind to a different argument than it did before. That case is declined.
     */
    private static int[] alignedPrefix(Type[] captures, Type[] liveArgs) {
        for (int kept = captures.length - 1; kept > 0; kept--) {
            int[] map = alignCaptures(Arrays.copyOf(captures, kept), liveArgs);
            if (map != null) return droppedTypesAreDistinct(captures, kept) ? map : null;
        }
        return null;
    }

    /**
     * Maps each capture to its own position when the target kept its parameter count and retyped
     * only parameters the handler never reads: 26.3 turned {@code ChunkGenerator.getMobsAt}'s
     * {@code Holder<Biome>} into a {@code Level}. A read capture may also narrow to a subtype, as
     * 26.3's {@code Block.playerDestroy} took a {@code ServerLevel} and {@code ServerPlayer}; those
     * are marked in {@code narrowed}. Returns {@code null} when a read capture changed type otherwise
     * or could also be another argument of the same type.
     */
    private int[] alignRetyped(Type[] captures, Type[] liveArgs, MethodNode handler, int[] slots, boolean[] narrowed) {
        if (captures.length == 0 || captures.length != liveArgs.length) return null;
        int[] map = new int[captures.length];
        for (int i = 0; i < captures.length; i++) {
            boolean read = readsSlot(handler, slots[i]);
            boolean same = captures[i].equals(liveArgs[i]);
            if (read && !same && narrowsTo(captures, liveArgs, i) && !writesSlot(handler, slots[i])) {
                narrowed[i] = true;
            } else if (read && (!same || count(liveArgs, captures[i]) > 1)) {
                return null;
            }
            map[i] = i;
        }
        return map;
    }

    /** Whether the live argument at {@code i} is a proven subtype of that capture alone. */
    private boolean narrowsTo(Type[] captures, Type[] liveArgs, int i) {
        Type capture = captures[i];
        Type live = liveArgs[i];
        if (capture.getSort() != Type.OBJECT || live.getSort() != Type.OBJECT) return false;
        if (count(captures, capture) > 1 || count(liveArgs, live) > 1) return false;
        if (host == null) return false;
        // The argument could be a moved old one when the old type is still passed or another capture fits it.
        if (count(liveArgs, capture) > 0 || fitsAnotherCapture(captures, live, i)) return false;
        // A value of the subtype is a value of the old type, so every use in the handler stays valid.
        return host.isSubtypeOf(live.getInternalName(), capture.getInternalName());
    }

    /** Whether {@code live} could carry a capture other than {@code i}: its type, a subtype of it, or a type it was widened to. */
    private boolean fitsAnotherCapture(Type[] captures, Type live, int i) {
        for (int j = 0; j < captures.length; j++) {
            if (j == i) continue;
            if (captures[j].equals(live)) return true;
            if (captures[j].getSort() != Type.OBJECT) continue;
            if (host.isSubtypeOf(live.getInternalName(), captures[j].getInternalName())) return true;
            // The host may have widened that other old parameter to the live type and moved it forward.
            if (host.isSubtypeOf(captures[j].getInternalName(), live.getInternalName())) return true;
        }
        return false;
    }

    /** Whether the method stores into {@code slot}, which a narrowed parameter must not take. */
    private static boolean writesSlot(MethodNode method, int slot) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof VarInsnNode var && var.var == slot && var.getOpcode() == Opcodes.ASTORE) return true;
        }
        return false;
    }

    private static boolean anyTrue(boolean[] flags) {
        for (boolean flag : flags) if (flag) return true;
        return false;
    }

    private static boolean droppedTypesAreDistinct(Type[] captures, int kept) {
        List<Type> keptTypes = Arrays.asList(captures).subList(0, kept);
        for (int i = kept; i < captures.length; i++) {
            if (keptTypes.contains(captures[i])) return false;
        }
        return true;
    }

    /** Whether the method reads any of the first {@code count} parameter slots. */
    private static boolean readsAnySlot(MethodNode method, int[] slots, int count) {
        for (int i = 0; i < count; i++) {
            if (readsSlot(method, slots[i])) return true;
        }
        return false;
    }

    private FuzzyMethodResolver.MethodInfo soleLiveTarget(AnnotationNode inject, String target) {
        return soleLiveTarget(inject, target, false);
    }

    /** The one host method a lone selector names; {@code <init>} counts only when {@code constructors} is set. */
    private FuzzyMethodResolver.MethodInfo soleLiveTarget(AnnotationNode inject, String target, boolean constructors) {
        Object selectors = value(inject, "method");
        if (!(selectors instanceof List<?> list) || list.size() != 1
                || !(list.get(0) instanceof String selector)) {
            return null;
        }
        int paren = selector.indexOf('(');
        String name = paren < 0 ? selector : selector.substring(0, paren);
        boolean constructor = constructors && name.equals("<init>");
        if (name.isEmpty() || name.contains(";") || name.contains("*") || (name.startsWith("<") && !constructor)) {
            return null;
        }
        if (paren >= 0 && !namesOnlyHostTypes(selector.substring(paren), constructor)) return null;
        List<FuzzyMethodResolver.MethodInfo> matches = new ArrayList<>();
        // The host index keeps constructors apart from methods.
        for (FuzzyMethodResolver.MethodInfo method : constructor ? host.getConstructors(target) : host.getDeclaredMethods(target)) {
            if (method.name().equals(name)) matches.add(method);
        }
        if (matches.size() != 1) return null;
        return matches.get(0);
    }

    /**
     * Whether every class a selector descriptor names exists on the host. A Fabric mod's selector
     * can be Yarn source text that only its refmap resolves; such text is a lookup key, not a host
     * name, so a same-named host method proves nothing and the selector is left alone.
     */
    private boolean namesOnlyHostTypes(String descriptor) {
        return namesOnlyHostTypes(descriptor, false);
    }

    /**
     * As above; a constructor selector may also name a class the host removed, when Minecraft's
     * own mappings name it, so it is no Yarn text. A class has one constructor to match, and the
     * handler must still never read what changed, as with a ServerLevel constructor hook that names
     * the ChunkProgressListener 26.x dropped.
     */
    private boolean namesOnlyHostTypes(String descriptor, boolean constructor) {
        Type[] types;
        try {
            Type method = Type.getMethodType(descriptor);
            types = Arrays.copyOf(method.getArgumentTypes(), method.getArgumentTypes().length + 1);
            types[types.length - 1] = method.getReturnType();
        } catch (RuntimeException malformed) {
            return false;
        }
        for (Type type : types) {
            Type element = type.getSort() == Type.ARRAY ? type.getElementType() : type;
            if (element.getSort() != Type.OBJECT) continue;
            String internal = element.getInternalName();
            if (internal.startsWith("net/minecraft/") && !hostHasClassOrMove(internal)
                    && !(constructor && mojangClassNames().contains(internal))) {
                return false;
            }
        }
        return true;
    }

    private static volatile Set<String> mojangClassNames;

    /** Every Mojang class name the intermediary table maps to, removed ones included. */
    private static Set<String> mojangClassNames() {
        Set<String> names = mojangClassNames;
        if (names == null) {
            names = new java.util.HashSet<>(
                    com.retromod.mapping.IntermediaryToMojangMapper.getInstance().getClassMap().values());
            mojangClassNames = names;
        }
        return names;
    }

    /** A class the host has, directly or through the registered class moves. */
    private boolean hostHasClassOrMove(String internal) {
        String name = internal;
        for (int hop = 0; hop < 8 && name != null; hop++) {
            if (host.hasClass(name)) return true;
            String next = classRedirects.get(name);
            name = name.equals(next) ? null : next;
        }
        return false;
    }

    /** Drops a stale descriptor from the selector once the handler matches the live layout. */
    private static void bareSelector(AnnotationNode inject, FuzzyMethodResolver.MethodInfo live) {
        List<Object> selectors = new ArrayList<>((List<?>) value(inject, "method"));
        String selector = (String) selectors.get(0);
        int paren = selector.indexOf('(');
        if (paren >= 0 && !selector.substring(paren).equals(live.descriptor())) {
            selectors.set(0, live.name());
            put(inject, "method", selectors);
        }
    }

    private static List<AnnotationNode> atPoints(AnnotationNode injector) {
        Object at = value(injector, "at");
        List<AnnotationNode> points = new ArrayList<>();
        if (at instanceof AnnotationNode single) points.add(single);
        if (at instanceof List<?> list) {
            for (Object entry : list) if (entry instanceof AnnotationNode node) points.add(node);
        }
        return points;
    }

    private static int callbackIndex(Type[] args) {
        for (int i = 0; i < args.length; i++) {
            if (args[i].getSort() == Type.OBJECT && (CALLBACK_INFO.equals(args[i].getInternalName())
                    || CALLBACK_INFO_RETURNABLE.equals(args[i].getInternalName()))) {
                return i;
            }
        }
        return -1;
    }

    private static int[] slots(Type[] args, int base) {
        int[] slots = new int[args.length];
        int slot = base;
        for (int i = 0; i < args.length; i++) {
            slots[i] = slot;
            slot += args[i].getSize();
        }
        return slots;
    }

    /** The callback type Mixin requires of an {@code @Inject} handler on a target that returns {@code returnType}. */
    static Type callbackFor(Type returnType) {
        return Type.getObjectType(returnType.getSort() == Type.VOID ? CALLBACK_INFO : CALLBACK_INFO_RETURNABLE);
    }

    /** Whether any instruction loads, stores or increments {@code slot}. */
    static boolean readsSlot(MethodNode method, int slot) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof VarInsnNode var && var.var == slot) return true;
            if (insn instanceof IincInsnNode inc && inc.var == slot) return true;
        }
        return false;
    }

    /** Whether the handler may cancel through the callback in {@code slot}, by calling cancel() or by passing it on. */
    private static boolean mayCancel(MethodNode handler, int slot) {
        for (AbstractInsnNode insn : handler.instructions) {
            if (insn instanceof MethodInsnNode call && isCallbackOwner(call.owner) && call.name.equals("cancel")) {
                return true;
            }
            if (insn instanceof VarInsnNode var && var.var == slot) {
                // Only a direct no-argument call on the callback is seen through; anything else may reach a cancel().
                AbstractInsnNode next = var.getNext();
                while (next != null && next.getOpcode() < 0) next = next.getNext();
                if (!(next instanceof MethodInsnNode use) || !isCallbackOwner(use.owner)
                        || Type.getArgumentTypes(use.desc).length != 0) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isCallbackOwner(String owner) {
        return owner.equals(CALLBACK_INFO) || owner.equals(CALLBACK_INFO_RETURNABLE);
    }

    /** Whether any instruction names a parameter slot below {@code oldParamEnd} that {@code slotMap} does not move. */
    private static boolean namesUnmappedSlot(MethodNode method, Map<Integer, Integer> slotMap, int oldParamEnd) {
        for (AbstractInsnNode insn : method.instructions) {
            int slot = insn instanceof VarInsnNode var ? var.var
                    : insn instanceof IincInsnNode inc ? inc.var : -1;
            if (slot >= 0 && slot < oldParamEnd && !slotMap.containsKey(slot)) return true;
        }
        return false;
    }

    /** Moves parameter slots through {@code slotMap} and shifts every body local by {@code delta}. */
    private static void remapLocals(MethodNode method, Map<Integer, Integer> slotMap,
            int oldParamEnd, int delta) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof VarInsnNode var) {
                var.var = remapSlot(var.var, slotMap, oldParamEnd, delta);
            } else if (insn instanceof IincInsnNode inc) {
                inc.var = remapSlot(inc.var, slotMap, oldParamEnd, delta);
            }
        }
        if (method.localVariables != null) {
            List<LocalVariableNode> kept = new ArrayList<>();
            for (LocalVariableNode local : method.localVariables) {
                if (local.index < oldParamEnd && !slotMap.containsKey(local.index)) continue;
                local.index = remapSlot(local.index, slotMap, oldParamEnd, delta);
                kept.add(local);
            }
            method.localVariables = kept;
        }
    }

    private static int remapSlot(int slot, Map<Integer, Integer> slotMap, int oldParamEnd, int delta) {
        if (slot >= oldParamEnd) return slot + delta;
        Integer mapped = slotMap.get(slot);
        return mapped != null ? mapped : slot;
    }

    // ---- shared helpers --------------------------------------------------------------------

    /** The single {@code @Mixin} target, or {@code null} for several targets or none. */
    static String soleRemappedTarget(ClassNode classNode) {
        AnnotationNode mixin = null;
        for (List<AnnotationNode> list : Arrays.asList(classNode.visibleAnnotations,
                classNode.invisibleAnnotations)) {
            if (list == null) continue;
            for (AnnotationNode annotation : list) {
                if (MIXIN_DESC.equals(annotation.desc)) mixin = annotation;
            }
        }
        if (mixin == null || Boolean.FALSE.equals(value(mixin, "remap"))) return null;
        List<String> targets = new ArrayList<>();
        if (value(mixin, "value") instanceof List<?> types) {
            for (Object type : types) if (type instanceof Type t) targets.add(t.getInternalName());
        }
        if (value(mixin, "targets") instanceof List<?> names) {
            for (Object name : names) if (name instanceof String s) targets.add(s.replace('.', '/'));
        }
        return targets.size() == 1 ? targets.get(0) : null;
    }

    private static List<AnnotationNode> injectors(MethodNode method) {
        List<AnnotationNode> found = new ArrayList<>();
        for (List<AnnotationNode> list : Arrays.asList(method.visibleAnnotations, method.invisibleAnnotations)) {
            if (list == null) continue;
            for (AnnotationNode annotation : list) {
                boolean injector = annotation.desc.startsWith(INJECTION_PREFIX)
                        || annotation.desc.startsWith(MIXINEXTRAS_INJECTOR_PREFIX);
                if (injector && !annotation.desc.contains("/callback/")) {
                    found.add(annotation);
                }
            }
        }
        return found;
    }

    private static AnnotationNode annotation(MethodNode method, String desc) {
        for (List<AnnotationNode> list : Arrays.asList(method.visibleAnnotations, method.invisibleAnnotations)) {
            if (list == null) continue;
            for (AnnotationNode annotation : list) if (desc.equals(annotation.desc)) return annotation;
        }
        return null;
    }

    private static boolean hasAnnotation(List<AnnotationNode> visible, List<AnnotationNode> invisible,
            String desc) {
        for (List<AnnotationNode> list : Arrays.asList(visible, invisible)) {
            if (list == null) continue;
            for (AnnotationNode annotation : list) if (desc.equals(annotation.desc)) return true;
        }
        return false;
    }

    private static void removeAnnotation(MethodNode method, String desc) {
        if (method.visibleAnnotations != null) method.visibleAnnotations.removeIf(a -> desc.equals(a.desc));
        if (method.invisibleAnnotations != null) method.invisibleAnnotations.removeIf(a -> desc.equals(a.desc));
    }

    private static void addAnnotation(MethodNode method, String desc) {
        if (method.visibleAnnotations == null) method.visibleAnnotations = new ArrayList<>();
        method.visibleAnnotations.add(new AnnotationNode(desc));
    }

    private static MethodNode findMethod(ClassNode classNode, String name, String desc) {
        for (MethodNode method : classNode.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) return method;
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

    private static void put(AnnotationNode annotation, String key, Object newValue) {
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i))) {
                annotation.values.set(i + 1, newValue);
                return;
            }
        }
        annotation.values.add(key);
        annotation.values.add(newValue);
    }
}
