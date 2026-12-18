/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.FuzzyMethodResolver;
import com.retromod.shim.common.LegacyCommandCalls264;
import com.retromod.shim.common.RebuiltApiClasses;
import com.retromod.util.RetromodLog;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.Frame;
import org.objectweb.asm.tree.analysis.SourceInterpreter;
import org.objectweb.asm.tree.analysis.SourceValue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/** Rebuilds an old hook on a command method 26.4 replaced on its new shape, handing it the arguments it read on 26.3. */
public final class MixinCommandHooks264 {

    private static final Logger LOGGER = LoggerFactory.getLogger("retromod-mixin");

    static final String COMMANDS = "net/minecraft/commands/Commands";
    static final String LOCATE = "net/minecraft/server/commands/LocateCommand";
    static final String PARSE_RESULTS = "Lcom/mojang/brigadier/ParseResults;";
    static final String SOURCE = "Lnet/minecraft/commands/CommandSourceStack;";
    static final String RESULT = "Lnet/minecraft/commands/ParseBox$Result;";
    private static final String STRING = "Ljava/lang/String;";
    private static final String CHAIN = "Lcom/mojang/brigadier/context/ContextChain;";
    private static final String KEY_RESULT_263 = "Lnet/minecraft/commands/arguments/ResourceOrTagKeyArgument$Result;";
    private static final String HOLDER_RESULT = "Lnet/minecraft/commands/arguments/ResourceOrTagArgument$Result;";
    // The rebuilt classes the hooks call, registered by the 26.4 step's command repairs.
    static final String PARSE_HELPER = LegacyCommandCalls264.PARSE_RESULTS_HELPER;
    static final String KEYS = RebuiltApiClasses.ROOT + "minecraft/commands/arguments/LegacyResourceOrTagKeys264";
    static final String KEY_RESULT = "L" + RebuiltApiClasses.ROOT + "minecraft/commands/arguments/LegacyResourceOrTagKeyResult;";
    private static final String HELPER_BACK = "(" + PARSE_RESULTS + PARSE_RESULTS + RESULT + ")" + RESULT;
    private static final String INJECT = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    private static final String MODIFY_VARIABLE = "Lorg/spongepowered/asm/mixin/injection/ModifyVariable;";
    private static final String CALLBACKS = "org/spongepowered/asm/mixin/injection/callback/";
    private static final String CALLBACK_INFO = CALLBACKS + "CallbackInfo";
    private static final String CALLBACK_RETURNABLE = CALLBACKS + "CallbackInfoReturnable";
    private static final String MIXIN_ANNOTATIONS = "Lorg/spongepowered/asm/mixin/";
    private static final String UNIQUE = "Lorg/spongepowered/asm/mixin/Unique;";

    /** Where one old argument comes from on 26.4: a new argument as it is, or a call on new arguments that rebuilds it. */
    record OldArgument(boolean asIs, int index, String owner, String name, String desc, int[] reads) {
        static OldArgument argument(int index) {
            return new OldArgument(true, index, null, null, null, null);
        }

        static OldArgument rebuilt(String owner, String name, String desc, int... reads) {
            return new OldArgument(false, -1, owner, name, desc, reads);
        }
    }

    /** A method 26.4 replaced, and how an old hook on it is rebuilt. */
    record Changed(String owner, String name, String oldDesc, boolean wasStatic, String newDesc,
            // How each old argument is rebuilt from the new ones, in the old order.
            List<OldArgument> oldArguments,
            // Points whose call moved to a new target, and points the new body no longer has.
            Map<String, String> movedPoints, Set<String> lostPoints,
            // Whether the new body keeps the old locals in their slots, and the rebuilt class the rebuilds call.
            boolean localsKept, String helper,
            // The type a translated handler may declare for an old argument type that a class move renamed.
            Map<String, String> movedTypes) {}

    private static final String HELPER_OF = "(" + SOURCE + RESULT + ")" + PARSE_RESULTS;
    private static final OldArgument PARSE_OF_PERFORM = OldArgument.rebuilt(PARSE_HELPER, "of", HELPER_OF, 0, 1);
    private static final OldArgument PARSE_OF_FINISH = OldArgument.rebuilt(PARSE_HELPER, "of", HELPER_OF, 1, 0);
    private static final String BUILDER = "Lcom/mojang/brigadier/context/CommandContextBuilder;";
    private static final String GET_CONTEXT = "Lcom/mojang/brigadier/ParseResults;getContext()" + BUILDER;
    private static final String OR_ELSE_THROW = "Ljava/util/Optional;orElseThrow(Ljava/util/function/Supplier;)Ljava/lang/Object;";
    private static final String SHOW_TAIL = "Lnet/minecraft/core/BlockPos;Lcom/mojang/datafixers/util/Pair;" + STRING
            + "ZLjava/time/Duration;)I";

    // Read in both hosts' bytecode: every other call and field point of each body is the same, in the same order.
    // performCommand lost its read of the source from the parse and calls finishParsing with 26.4's parse result.
    static final Changed PERFORM = new Changed(COMMANDS, "performCommand", "(" + PARSE_RESULTS + STRING + ")V", false,
            "(" + SOURCE + RESULT + STRING + ")V", List.of(PARSE_OF_PERFORM, OldArgument.argument(2)),
            Map.of("L" + COMMANDS + ";finishParsing(" + PARSE_RESULTS + STRING + SOURCE + ")" + CHAIN,
                    "L" + COMMANDS + ";finishParsing(" + RESULT + SOURCE + ")" + CHAIN,
                    "Lnet/minecraft/SharedConstants;IS_RUNNING_IN_IDE:Z", "Lnet/minecraft/util/DevUtil;IS_RUNNING_IN_IDE:Z"),
            Set.of(GET_CONTEXT, BUILDER + "getSource()Ljava/lang/Object;"),
            false, PARSE_HELPER, Map.of());
    // finishParsing validated and built the parse itself; 26.4's parse result does both in unpack, at the same place.
    static final Changed FINISH = new Changed(COMMANDS, "finishParsing", "(" + PARSE_RESULTS + STRING + SOURCE + ")" + CHAIN, true,
            "(" + RESULT + SOURCE + ")" + CHAIN,
            List.of(PARSE_OF_FINISH, OldArgument.rebuilt(PARSE_HELPER, "commandString", "(" + RESULT + ")" + STRING, 0),
                    OldArgument.argument(1)),
            Map.of("L" + COMMANDS + ";validateParseResults(" + PARSE_RESULTS + ")V", RESULT + "unpack()" + CHAIN),
            Set.of(GET_CONTEXT, BUILDER + "build(Ljava/lang/String;)Lcom/mojang/brigadier/context/CommandContext;",
                    CHAIN + "tryFlatten(Lcom/mojang/brigadier/context/CommandContext;)Ljava/util/Optional;", OR_ELSE_THROW),
            false, PARSE_HELPER, Map.of());
    // locateStructure takes 26.4's holder result for the key result; its locals keep their slots and types.
    static final Changed LOCATE_STRUCTURE = new Changed(LOCATE, "locateStructure", "(" + SOURCE + KEY_RESULT_263 + ")I", true,
            "(" + SOURCE + HOLDER_RESULT + ")I",
            List.of(OldArgument.argument(0), OldArgument.rebuilt(KEYS, "fromHolders", "(" + HOLDER_RESULT + ")" + KEY_RESULT, 1)),
            Map.of("Lnet/minecraft/commands/arguments/ResourceOrTagKeyArgument$Result;asPrintable()Ljava/lang/String;",
                    "Lnet/minecraft/commands/arguments/ResourceOrTagArgument$Result;asPrintable()Ljava/lang/String;",
                    "L" + LOCATE + ";showLocateResult(" + SOURCE + KEY_RESULT_263 + SHOW_TAIL,
                    "L" + LOCATE + ";showLocateResult(" + SOURCE + HOLDER_RESULT + SHOW_TAIL),
            Set.of("L" + LOCATE + ";getHolders(" + KEY_RESULT_263 + "Lnet/minecraft/core/Registry;)Ljava/util/Optional;", OR_ELSE_THROW),
            true, KEYS, Map.of(KEY_RESULT_263, KEY_RESULT));
    static final List<Changed> CHANGES = List.of(PERFORM, FINISH, LOCATE_STRUCTURE);
    private static final List<byte[]> MARKERS = List.of(COMMANDS.getBytes(StandardCharsets.ISO_8859_1),
            LOCATE.getBytes(StandardCharsets.ISO_8859_1));

    private MixinCommandHooks264() {}

    /** Returns the mixin with its old hooks rebuilt on the host's new methods, or the same bytes; {@code registered} names synthetics. */
    public static byte[] apply(byte[] classBytes, FuzzyMethodResolver host, MixinLinkCheck links, Predicate<String> registered) {
        if (classBytes == null || host == null || !host.isIndexed() || MARKERS.stream().noneMatch(m -> contains(classBytes, m))) {
            return classBytes;
        }
        List<Changed> live = new ArrayList<>();
        for (Changed changed : CHANGES) {
            // Only a host that replaced the method, as 26.4 did, gets the rebuild, and only when the step that owns the helper ran.
            if (hasStatic(host, changed.owner(), changed.name(), changed.newDesc())
                    && !host.hasMethod(changed.owner(), changed.name(), changed.oldDesc()) && registered.test(changed.helper())) {
                live.add(changed);
            }
        }
        if (live.isEmpty()) return classBytes;
        ClassNode mixin = new ClassNode();
        try {
            new ClassReader(classBytes).accept(mixin, 0);
        } catch (RuntimeException unreadable) {
            return classBytes;
        }
        String target = MixinHostDriftRepair.soleRemappedTarget(mixin);
        if ((mixin.access & Opcodes.ACC_INTERFACE) != 0 || target == null) return classBytes;
        live.removeIf(changed -> !changed.owner().equals(target));
        // Every hook is planned before anything changes, so a mixin with one hook that cannot be rebuilt stays whole.
        Map<MethodNode, Plan> plans = new LinkedHashMap<>();
        for (MethodNode method : mixin.methods) {
            Hook hook = hookOf(method, live);
            if (hook == null) continue;
            Plan plan = plan(mixin, method, hook, host);
            if (plan.declined != null) return declined(classBytes, mixin, method.name + ": " + plan.declined);
            plans.put(method, plan);
        }
        if (plans.isEmpty()) return classBytes;
        Set<MethodNode> changed = new LinkedHashSet<>();
        for (Map.Entry<MethodNode, Plan> entry : plans.entrySet()) {
            changed.addAll(entry.getValue().helpers);
            rebuild(entry.getKey(), entry.getValue());
            changed.add(entry.getKey());
        }
        // The rebuilt hook runs where Mixin skipped it before, so everything the mixin's code loads must link on the host.
        String missing = links == null ? null : links.firstMissing(mixin, null);
        if (missing != null) return declined(classBytes, mixin, "its code needs " + missing + ", which this host lacks");
        byte[] written = withFramesFor(mixin, changed);
        if (written == null) return declined(classBytes, mixin, "its rebuilt hooks' frames could not be computed");
        for (Map.Entry<MethodNode, Plan> entry : plans.entrySet()) {
            Changed method = entry.getValue().hook.changed();
            LOGGER.debug("Rebuilt the Mixin hook {}.{} on the host's {}.{}{}, with the arguments it read before",
                    mixin.name.replace('/', '.'), entry.getKey().name, method.owner().replace('/', '.'), method.name(), method.newDesc());
        }
        return written;
    }

    private static boolean hasStatic(FuzzyMethodResolver host, String owner, String name, String desc) {
        for (FuzzyMethodResolver.MethodInfo method : host.getDeclaredMethods(owner)) {
            if (method.name().equals(name) && method.descriptor().equals(desc)) return (method.access() & Opcodes.ACC_STATIC) != 0;
        }
        return false;
    }

    private static byte[] declined(byte[] classBytes, ClassNode mixin, String reason) {
        LOGGER.debug(RetromodLog.DETAIL, "Left the Mixin {} as it was: an old command hook was not rebuilt, because {}",
                mixin.name, reason);
        return classBytes;
    }

    /** An injector on a replaced method: its annotation, whether it modifies a variable, and the method it names. */
    record Hook(AnnotationNode annotation, boolean modifiesVariable, Changed changed) {}

    /** The hook a method declares on a replaced method, or null when it names none or also names something else. */
    private static Hook hookOf(MethodNode method, List<Changed> live) {
        for (List<AnnotationNode> list : Arrays.asList(method.visibleAnnotations, method.invisibleAnnotations)) {
            if (list == null) continue;
            for (AnnotationNode annotation : list) {
                boolean modifies = MODIFY_VARIABLE.equals(annotation.desc);
                if (!modifies && !INJECT.equals(annotation.desc)) continue;
                if (!(value(annotation, "method") instanceof List<?> selectors) || selectors.size() != 1
                        || !(selectors.get(0) instanceof String selector)) {
                    continue;
                }
                for (Changed changed : live) {
                    if (names(selector, changed)) return new Hook(annotation, modifies, changed);
                }
            }
        }
        return null;
    }

    /** Whether a selector names the old method: its name alone, or with its old descriptor, with or without the owner. */
    private static boolean names(String selector, Changed changed) {
        String qualifier = "L" + changed.owner() + ";";
        String member = selector.startsWith(qualifier) ? selector.substring(qualifier.length()) : selector;
        return member.equals(changed.name()) || member.equals(changed.name() + changed.oldDesc());
    }

    /** How one hook is rebuilt: its new descriptor, where each old slot goes, and the helpers it calls on {@code this}. */
    private static final class Plan {
        Hook hook;
        String newDesc;
        int oldParamSize;
        int newParamSize;
        // Old argument slots and their recipes, and old slots that move to a new slot as they are (callback, captured locals).
        final Map<Integer, OldArgument> rebuilt = new LinkedHashMap<>();
        final Map<Integer, Integer> moved = new LinkedHashMap<>();
        int variableSlot = -1;
        final Map<VarInsnNode, MethodInsnNode> receivers = new IdentityHashMap<>();
        final List<MethodNode> helpers = new ArrayList<>();
        final List<String[]> points = new ArrayList<>();
        // Why the hook cannot be rebuilt, or null.
        String declined;

        Plan declined(String reason) {
            declined = reason;
            return this;
        }
    }

    /** Plans one hook; the plan says why it cannot be rebuilt when it cannot. */
    private static Plan plan(ClassNode mixin, MethodNode handler, Hook hook, FuzzyMethodResolver host) {
        AnnotationNode annotation = hook.annotation();
        Changed changed = hook.changed();
        Plan plan = new Plan();
        plan.hook = hook;
        // A slice names positions of the old body; captured locals hold only where the new body kept them in place.
        if (value(annotation, "slice") != null) return plan.declined("it slices the method");
        if (value(annotation, "locals") != null && !changed.localsKept()) {
            return plan.declined("it captures the method's locals, which moved");
        }
        // MixinExtras sugar such as @Local names the target's locals, which hold where they stayed, if the parameters keep their places.
        boolean sameCount = Type.getArgumentTypes(changed.oldDesc()).length == Type.getArgumentTypes(changed.newDesc()).length;
        if (hasParameterAnnotations(handler) && !(changed.localsKept() && sameCount)) {
            return plan.declined("a parameter is annotated, as MixinExtras' sugar is");
        }
        if ((handler.access & Opcodes.ACC_STATIC) == 0 && changed.wasStatic()) {
            return plan.declined("it is an instance handler on a static method");
        }
        String reason = planPoints(annotation, changed, plan);
        if (reason == null) {
            reason = hook.modifiesVariable() ? planVariable(handler, annotation, changed, plan) : planInject(handler, changed, plan);
        }
        // An instance hook moves onto a static method, so the helpers it calls on this become static first.
        if (reason == null && (handler.access & Opcodes.ACC_STATIC) == 0) {
            reason = planReceivers(mixin, handler, host, changed.owner(), plan);
        }
        return reason == null ? plan : plan.declined(reason);
    }

    /** Collects each point's new target; HEAD, RETURN and TAIL hold on 26.4, as does every call or field the new body kept. */
    private static String planPoints(AnnotationNode annotation, Changed changed, Plan plan) {
        Object at = value(annotation, "at");
        List<?> points = at instanceof List<?> list ? list : at == null ? List.of() : List.of(at);
        for (Object point : points) {
            if (!(point instanceof AnnotationNode node)) return "an injection point is unreadable";
            Object kind = value(node, "value");
            Object target = value(node, "target");
            if ("HEAD".equals(kind) || "RETURN".equals(kind) || "TAIL".equals(kind)) continue;
            if (!("INVOKE".equals(kind) || "INVOKE_ASSIGN".equals(kind) || "FIELD".equals(kind)) || !(target instanceof String text)) {
                return "its point " + kind + " is not one this repair follows";
            }
            if (changed.lostPoints().contains(text)) return "26.4's " + changed.name() + " no longer has the point " + text;
            String moved = changed.movedPoints().get(text);
            if (moved != null) plan.points.add(new String[] {text, moved});
        }
        return null;
    }

    /** An {@code @Inject} handler: every old argument or none, its callback, and captured locals where they stayed in place. */
    private static String planInject(MethodNode handler, Changed changed, Plan plan) {
        Type[] args = Type.getArgumentTypes(handler.desc);
        if (Type.getReturnType(handler.desc) != Type.VOID_TYPE) return "its descriptor is not a callback's";
        int callback = -1;
        for (int i = 0; i < args.length && callback < 0; i++) {
            if (args[i].getSort() == Type.OBJECT && args[i].getInternalName().startsWith(CALLBACKS)) callback = i;
        }
        if (callback < 0) return "it takes no callback";
        // Mixin wants exactly CallbackInfo on a void method and CallbackInfoReturnable on any other, even with require = 0.
        boolean returnsVoid = Type.getReturnType(changed.newDesc()).getSort() == Type.VOID;
        if (!args[callback].getInternalName().equals(returnsVoid ? CALLBACK_INFO : CALLBACK_RETURNABLE)) {
            return "its callback type does not fit what 26.4's " + changed.name() + " returns";
        }
        if (callback < args.length - 1 && !changed.localsKept()) return "it takes more after its callback";
        Type[] old = Type.getArgumentTypes(changed.oldDesc());
        boolean callbackOnly = callback == 0;
        if (!callbackOnly && !sameArguments(Arrays.copyOf(args, callback), old, changed)) return "its arguments are not the old method's";
        int base = (handler.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
        Type[] fresh = Type.getArgumentTypes(changed.newDesc());
        StringBuilder desc = new StringBuilder("(");
        if (!callbackOnly) for (Type type : fresh) desc.append(type.getDescriptor());
        int oldSlot = base;
        int newSlot = callbackOnly ? 0 : slotsOf(fresh);
        for (int i = 0; i < args.length; i++) {
            if (i < callback) {
                plan.rebuilt.put(oldSlot, changed.oldArguments().get(i));
            } else {
                // The callback and every captured local keep their order after the new arguments.
                desc.append(args[i].getDescriptor());
                plan.moved.put(oldSlot, newSlot);
                newSlot += args[i].getSize();
            }
            oldSlot += args[i].getSize();
        }
        plan.newDesc = desc.append(")V").toString();
        plan.oldParamSize = oldSlot;
        plan.newParamSize = newSlot;
        return null;
    }

    /** Whether the handler's argument types are the old method's, or the type a class move gave a translated handler. */
    private static boolean sameArguments(Type[] handler, Type[] old, Changed changed) {
        if (handler.length != old.length) return false;
        for (int i = 0; i < old.length; i++) {
            String have = handler[i].getDescriptor();
            if (!have.equals(old[i].getDescriptor()) && !have.equals(changed.movedTypes().get(old[i].getDescriptor()))) return false;
        }
        return true;
    }

    /** A {@code @ModifyVariable} of the old parse results among the arguments: it modifies 26.4's parse result instead. */
    private static String planVariable(MethodNode handler, AnnotationNode annotation, Changed changed, Plan plan) {
        if (!changed.helper().equals(PARSE_HELPER)) return "only a parse result variable is rebuilt";
        if (!Boolean.TRUE.equals(value(annotation, "argsOnly"))) return "it picks a local, not an argument";
        for (String key : List.of("index", "ordinal", "name")) {
            if (value(annotation, key) != null) return "it picks its variable by " + key;
        }
        if (!handler.desc.equals("(" + PARSE_RESULTS + ")" + PARSE_RESULTS)) return "it captures more than the parse results";
        // The handler takes 26.4's parse result and captures the target's arguments after it, which hold the source.
        Type[] fresh = Type.getArgumentTypes(changed.newDesc());
        StringBuilder desc = new StringBuilder("(").append(RESULT);
        for (Type type : fresh) desc.append(type.getDescriptor());
        plan.newDesc = desc.append(')').append(RESULT).toString();
        int base = (handler.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
        plan.oldParamSize = base + 1;
        plan.newParamSize = 1 + slotsOf(fresh);
        // The source the rebuild reads is a captured argument, one slot after the variable.
        OldArgument parse = changed.oldArguments().get(0);
        plan.rebuilt.put(base, OldArgument.rebuilt(parse.owner(), parse.name(), parse.desc(), 1 + parse.reads()[0], 0));
        plan.variableSlot = base;
        return null;
    }

    private static int slotsOf(Type[] types) {
        int slots = 0;
        for (Type type : types) slots += type.getSize();
        return slots;
    }

    /** Plans each read of {@code this}: only as the receiver of the mixin's own helpers, which read no instance state either. */
    private static String planReceivers(ClassNode mixin, MethodNode handler, FuzzyMethodResolver host, String target, Plan plan) {
        List<VarInsnNode> loads = new ArrayList<>();
        for (AbstractInsnNode insn : handler.instructions) {
            if (insn instanceof VarInsnNode var && var.var == 0) {
                if (var.getOpcode() != Opcodes.ALOAD) return "it writes its instance slot";
                loads.add(var);
            }
            if (insn instanceof IincInsnNode inc && inc.var == 0) return "it writes its instance slot";
        }
        if (loads.isEmpty()) return null;
        // A helper of a mixin with interfaces or a superclass may implement or override something; it stays an instance method.
        if (!mixin.interfaces.isEmpty() || !"java/lang/Object".equals(mixin.superName)) {
            return "it reads its instance, and its mixin has supertypes";
        }
        Frame<SourceValue>[] frames;
        try {
            frames = new Analyzer<>(new SourceInterpreter()).analyze(mixin.name, handler);
        } catch (AnalyzerException | RuntimeException e) {
            return "its code could not be analyzed";
        }
        AbstractInsnNode[] insns = handler.instructions.toArray();
        for (int i = 0; i < insns.length; i++) {
            if (!(insns[i] instanceof MethodInsnNode call) || !call.owner.equals(mixin.name) || frames[i] == null
                    || (call.getOpcode() != Opcodes.INVOKEVIRTUAL && call.getOpcode() != Opcodes.INVOKESPECIAL)) {
                continue;
            }
            Frame<SourceValue> frame = frames[i];
            SourceValue receiver = frame.getStack(frame.getStackSize() - 1 - Type.getArgumentTypes(call.desc).length);
            if (receiver.insns.size() != 1 || !(receiver.insns.iterator().next() instanceof VarInsnNode load) || !loads.contains(load)) {
                continue;
            }
            MethodNode helper = method(mixin, call.name, call.desc);
            String reason = helper == null ? "it calls " + call.name + ", which its mixin does not declare"
                    : staticable(mixin, handler, helper, host, target);
            if (reason != null) return reason;
            plan.receivers.put(load, call);
            if (!plan.helpers.contains(helper)) plan.helpers.add(helper);
        }
        for (VarInsnNode load : loads) {
            if (!plan.receivers.containsKey(load)) return "it reads its instance other than to call its own helpers";
        }
        return null;
    }

    /** Why a helper must stay an instance method, or null when it can become private and static. */
    private static String staticable(ClassNode mixin, MethodNode handler, MethodNode helper, FuzzyMethodResolver host, String target) {
        if ((helper.access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0 || helper.name.startsWith("<")) {
            return "its helper " + helper.name + " is not a plain instance method";
        }
        for (List<AnnotationNode> list : Arrays.asList(helper.visibleAnnotations, helper.invisibleAnnotations)) {
            if (list == null) continue;
            for (AnnotationNode annotation : list) {
                if (annotation.desc.startsWith(MIXIN_ANNOTATIONS) && !UNIQUE.equals(annotation.desc)) {
                    return "its helper " + helper.name + " is a Mixin member";
                }
            }
        }
        for (AbstractInsnNode insn : helper.instructions) {
            if (insn instanceof VarInsnNode var && var.var == 0) return "its helper " + helper.name + " reads its instance";
            if (insn instanceof IincInsnNode inc && inc.var == 0) return "its helper " + helper.name + " writes its instance slot";
        }
        if (host.hasMethod(target, helper.name, helper.desc)) return "its helper " + helper.name + " has a name the target has";
        // Mixin merges the helper into the game class, so a caller other than the hook would still call it on an instance.
        for (MethodNode other : mixin.methods) {
            if (other != handler && calls(mixin, other, helper)) return "its helper " + helper.name + " has other callers";
        }
        return null;
    }

    /** Whether {@code method} calls {@code helper} or names it in a method handle. */
    private static boolean calls(ClassNode mixin, MethodNode method, MethodNode helper) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(mixin.name) && call.name.equals(helper.name)
                    && call.desc.equals(helper.desc)) {
                return true;
            }
            List<Object> constants = new ArrayList<>();
            if (insn instanceof InvokeDynamicInsnNode indy) {
                constants.add(indy.bsm);
                constants.addAll(Arrays.asList(indy.bsmArgs));
            }
            if (insn instanceof LdcInsnNode ldc) constants.add(ldc.cst);
            for (Object constant : constants) {
                if (constant instanceof Handle handle && handle.getOwner().equals(mixin.name) && handle.getName().equals(helper.name)
                        && handle.getDesc().equals(helper.desc)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Applies a plan: helpers static, the selector and points on the new method, the handler retyped with its old arguments rebuilt. */
    private static void rebuild(MethodNode handler, Plan plan) {
        // Each helper call loses its receiver, and the helper its instance slot.
        for (Map.Entry<VarInsnNode, MethodInsnNode> entry : plan.receivers.entrySet()) {
            handler.instructions.remove(entry.getKey());
            entry.getValue().setOpcode(Opcodes.INVOKESTATIC);
            entry.getValue().itf = false;
        }
        for (MethodNode helper : plan.helpers) {
            MixinStaticTargetHandlers.makeStatic(helper);
            // Mixin refuses a static mixin method that is not private.
            helper.access = (helper.access & ~(Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED)) | Opcodes.ACC_PRIVATE;
        }
        Changed changed = plan.hook.changed();
        AnnotationNode annotation = plan.hook.annotation();
        setValue(annotation, "method", new ArrayList<>(List.of(changed.name() + changed.newDesc())));
        for (String[] point : plan.points) retarget(annotation, point[0], point[1]);
        retype(handler, plan);
    }

    /** Points every {@code at} whose target is {@code from} at {@code to}, keeping the annotation's own list form. */
    private static void retarget(AnnotationNode annotation, String from, String to) {
        Object at = value(annotation, "at");
        List<?> points = at instanceof List<?> list ? list : List.of(at);
        for (Object point : points) {
            if (point instanceof AnnotationNode node && from.equals(value(node, "target"))) setValue(node, "target", to);
        }
    }

    /** Gives the handler the new descriptor, a prologue that rebuilds each old argument, and each old slot its new home. */
    private static void retype(MethodNode handler, Plan plan) {
        int delta = plan.newParamSize - plan.oldParamSize;
        int fresh = handler.maxLocals + Math.max(delta, 0);
        Map<Integer, Integer> slots = new LinkedHashMap<>(plan.moved);
        InsnList prologue = new InsnList();
        List<Integer> rebuiltSlots = new ArrayList<>();
        for (Map.Entry<Integer, OldArgument> entry : plan.rebuilt.entrySet()) {
            OldArgument argument = entry.getValue();
            if (argument.asIs()) {
                slots.put(entry.getKey(), argument.index());
                continue;
            }
            // A rebuilt argument is computed once, before the hook's own code, into a local of its own.
            for (int read : argument.reads()) prologue.add(new VarInsnNode(Opcodes.ALOAD, read));
            prologue.add(new MethodInsnNode(Opcodes.INVOKESTATIC, argument.owner(), argument.name(), argument.desc(), false));
            prologue.add(new VarInsnNode(Opcodes.ASTORE, fresh));
            rebuiltSlots.add(fresh);
            slots.put(entry.getKey(), fresh++);
        }
        for (AbstractInsnNode insn : handler.instructions) {
            if (insn instanceof VarInsnNode var) var.var = moved(var.var, slots, plan.oldParamSize, delta);
            if (insn instanceof IincInsnNode inc) inc.var = moved(inc.var, slots, plan.oldParamSize, delta);
        }
        // A modified variable goes back as 26.4's parse result: the original when the hook kept it, or the hook's own parse.
        if (plan.variableSlot >= 0) {
            int given = slots.get(plan.variableSlot);
            for (AbstractInsnNode insn : handler.instructions.toArray()) {
                if (insn.getOpcode() != Opcodes.ARETURN) continue;
                InsnList back = new InsnList();
                back.add(new VarInsnNode(Opcodes.ALOAD, given));
                back.add(new VarInsnNode(Opcodes.ALOAD, 0));
                back.add(new MethodInsnNode(Opcodes.INVOKESTATIC, PARSE_HELPER, "resultFor", HELPER_BACK, false));
                handler.instructions.insertBefore(insn, back);
            }
        }
        LabelNode start = new LabelNode();
        LabelNode afterPrologue = new LabelNode();
        coverWithOpeningTryBlocks(handler, prologue, rebuiltSlots);
        prologue.insert(start);
        prologue.add(afterPrologue);
        handler.instructions.insert(prologue);
        retypeLocals(handler, plan, slots, delta, start, afterPrologue);
        handler.desc = plan.newDesc;
        handler.signature = null;
        handler.parameters = null;
        handler.access = (handler.access & ~(Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED)) | Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC;
        handler.maxLocals = fresh;
    }

    /** Opens each try block that opened at the hook's first instruction at the rebuild instead, so the rebuild runs inside it. */
    private static void coverWithOpeningTryBlocks(MethodNode handler, InsnList prologue, List<Integer> rebuiltSlots) {
        if (rebuiltSlots.isEmpty() || handler.tryCatchBlocks == null || handler.tryCatchBlocks.isEmpty()) return;
        Set<LabelNode> opening = new HashSet<>();
        for (AbstractInsnNode insn = handler.instructions.getFirst(); insn != null && insn.getOpcode() < 0; insn = insn.getNext()) {
            if (insn instanceof LabelNode label) opening.add(label);
        }
        List<TryCatchBlockNode> covering = new ArrayList<>();
        for (TryCatchBlockNode block : handler.tryCatchBlocks) {
            if (opening.contains(block.start)) covering.add(block);
        }
        if (covering.isEmpty()) return;
        // The rebuilt locals hold null until they are rebuilt, so a catch that reads one still verifies when the rebuild threw.
        InsnList cleared = new InsnList();
        for (int slot : rebuiltSlots) {
            cleared.add(new InsnNode(Opcodes.ACONST_NULL));
            cleared.add(new VarInsnNode(Opcodes.ASTORE, slot));
        }
        LabelNode covered = new LabelNode();
        cleared.add(covered);
        prologue.insert(cleared);
        for (TryCatchBlockNode block : covering) block.start = covered;
    }

    private static int moved(int slot, Map<Integer, Integer> slots, int oldParamSize, int delta) {
        Integer mapped = slots.get(slot);
        if (mapped != null) return mapped;
        return slot >= oldParamSize ? slot + delta : slot;
    }

    /** Moves the local variable table with the slots, names the new arguments, and drops the instance. */
    private static void retypeLocals(MethodNode handler, Plan plan, Map<Integer, Integer> slots, int delta, LabelNode start,
            LabelNode afterPrologue) {
        if (handler.localVariables == null) return;
        boolean wasStatic = (handler.access & Opcodes.ACC_STATIC) != 0;
        LabelNode end = null;
        List<LocalVariableNode> kept = new ArrayList<>();
        Set<Integer> named = new HashSet<>();
        for (LocalVariableNode local : handler.localVariables) {
            end = local.end;
            if (!wasStatic && local.index == 0) continue;
            boolean wasParameter = local.index < plan.oldParamSize;
            Integer mapped = slots.get(local.index);
            local.index = moved(local.index, slots, plan.oldParamSize, delta);
            // A rebuilt argument holds from the end of the rebuild; an argument that stays one holds from the first instruction.
            if (mapped != null && mapped >= plan.newParamSize) local.start = afterPrologue;
            else if (wasParameter && local.index < plan.newParamSize) local.start = start;
            if (local.index < plan.newParamSize) named.add(local.index);
            kept.add(local);
        }
        if (end != null) {
            int slot = 0;
            for (Type arg : Type.getArgumentTypes(plan.newDesc)) {
                if (!named.contains(slot)) kept.add(new LocalVariableNode("argument" + slot, arg.getDescriptor(), null, start, end, slot));
                slot += arg.getSize();
            }
        }
        handler.localVariables = kept;
    }

    private static boolean hasParameterAnnotations(MethodNode method) {
        for (List<AnnotationNode>[] parameters : Arrays.asList(method.visibleParameterAnnotations, method.invisibleParameterAnnotations)) {
            if (parameters == null) continue;
            for (List<AnnotationNode> annotations : parameters) {
                if (annotations != null && !annotations.isEmpty()) return true;
            }
        }
        return false;
    }

    private static MethodNode method(ClassNode owner, String name, String desc) {
        for (MethodNode method : owner.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) return method;
        }
        return null;
    }

    /** Writes the class with frames computed again for the changed methods; the others keep theirs. Null when that fails. */
    private static byte[] withFramesFor(ClassNode node, Set<MethodNode> changed) {
        try {
            ClassWriter computing = new com.retromod.util.SafeClassWriter(ClassWriter.COMPUTE_FRAMES);
            node.accept(computing);
            ClassNode computed = new ClassNode();
            new ClassReader(computing.toByteArray()).accept(computed, 0);
            for (int i = 0; i < node.methods.size(); i++) {
                if (changed.contains(node.methods.get(i))) node.methods.set(i, computed.methods.get(i));
            }
            ClassWriter writer = new ClassWriter(0);
            node.accept(writer);
            return writer.toByteArray();
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    private static Object value(AnnotationNode annotation, String key) {
        if (annotation.values == null) return null;
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i))) return annotation.values.get(i + 1);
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
        annotation.values.add(key);
        annotation.values.add(value);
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
