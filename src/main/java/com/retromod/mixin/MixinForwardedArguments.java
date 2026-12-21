/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.SourceInterpreter;
import org.objectweb.asm.tree.analysis.SourceValue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Passes the arguments a wrapped call gained on through an old {@code @WrapOperation} or {@code @Redirect} handler's own calls. */
final class MixinForwardedArguments {

    static final String REDIRECT = "Lorg/spongepowered/asm/mixin/injection/Redirect;";
    static final String WRAP_OPERATION = "Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;";
    static final Set<String> WRAP_WITH_CONDITION = Set.of(
            "Lcom/llamalad7/mixinextras/injector/WrapWithCondition;",
            "Lcom/llamalad7/mixinextras/injector/v2/WrapWithCondition;");
    private static final String OPERATION = "com/llamalad7/mixinextras/injector/wrapoperation/Operation";
    private static final String OPERATION_CALL = "([Ljava/lang/Object;)Ljava/lang/Object;";
    private static final String LAMBDA_FACTORY = "java/lang/invoke/LambdaMetafactory";
    private static final String LOCAL = "Lcom/llamalad7/mixinextras/sugar/Local;";
    // Sugar MixinExtras resolves in the method the handler injects into, which a grown call leaves as it was.
    private static final Set<String> SUGAR = Set.of(LOCAL, "Lcom/llamalad7/mixinextras/sugar/Share;",
            "Lcom/llamalad7/mixinextras/sugar/Cancellable;");

    private MixinForwardedArguments() {}

    /** Whether a handler of this injector receives the wrapped call's arguments, so a grown call can retype it. */
    static boolean mirrorsCall(String injectorDesc) {
        return REDIRECT.equals(injectorDesc) || WRAP_OPERATION.equals(injectorDesc) || WRAP_WITH_CONDITION.contains(injectorDesc);
    }

    /** The sugar parameters of a call-mirroring handler, with the arguments its {@code @Local(argsOnly = true)} pick. */
    record Sugar(boolean present, List<ArgumentCapture> captures) {
        static final Sugar NONE = new Sugar(false, List.of());
    }

    /** One {@code @Local(argsOnly = true)}: the type it picks and the ordinal or local slot it names, each -1 when unset. */
    record ArgumentCapture(Type type, int ordinal, int index) {}

    /** The handler parameter sugar starts at: after the call's receiver and arguments, and after a wrap's Operation. */
    static int firstSugarParameter(String injectorDesc, int receiverOffset, int oldCount) {
        return receiverOffset + oldCount + (WRAP_OPERATION.equals(injectorDesc) ? 1 : 0);
    }

    /** The handler's sugar from parameter {@code firstSugar} on, or null for a parameter annotation a grown call may change. */
    static Sugar sugar(MethodNode handler, int firstSugar) {
        Type[] args = Type.getArgumentTypes(handler.desc);
        List<ArgumentCapture> captures = new ArrayList<>();
        boolean present = false;
        for (List<AnnotationNode>[] table : List.of(nonNull(handler.visibleParameterAnnotations),
                nonNull(handler.invisibleParameterAnnotations))) {
            if (table.length == 0) continue;
            // A shortened table counts synthetic parameters its own way, which this cannot follow.
            if (table.length != args.length) return null;
            for (int i = 0; i < table.length; i++) {
                if (table[i] == null) continue;
                for (AnnotationNode annotation : table[i]) {
                    if (!annotation.desc.startsWith("Lorg/spongepowered/") && !annotation.desc.startsWith("Lcom/llamalad7/")) continue;
                    // Only @Share, @Cancellable and @Local(argsOnly = true) after the mirrored arguments are shown to keep
                    // their meaning when the call grows.
                    if (i < firstSugar || !SUGAR.contains(annotation.desc)) return null;
                    present = true;
                    if (!LOCAL.equals(annotation.desc)) continue;
                    ArgumentCapture capture = argumentCapture(annotation, args[i]);
                    if (capture == null) return null;
                    captures.add(capture);
                }
            }
        }
        return present ? new Sugar(true, List.copyOf(captures)) : Sugar.NONE;
    }

    /** The argument a {@code @Local} picks, or null for a local of the method's body, a name, or a reference type. */
    private static ArgumentCapture argumentCapture(AnnotationNode local, Type parameter) {
        // A body local depends on the injected method's code at the call, which only argsOnly rules out here.
        if (!Boolean.TRUE.equals(annotationValue(local, "argsOnly")) || annotationValue(local, "name") != null) return null;
        Type type = annotationValue(local, "type") instanceof Type explicit && explicit.getSort() == Type.OBJECT
                ? explicit : parameter;
        // A LocalRef holds a type the descriptor does not say.
        if (type.getSort() == Type.OBJECT && type.getInternalName().startsWith("com/llamalad7/mixinextras/sugar/ref/")) return null;
        int ordinal = annotationValue(local, "ordinal") instanceof Integer n ? n : -1;
        int index = annotationValue(local, "index") instanceof Integer n ? n : -1;
        return new ArgumentCapture(type, ordinal, index);
    }

    /** Whether each capture picks exactly one argument of host method {@code desc}, as Mixin's discriminator would. */
    static boolean capturesResolve(List<ArgumentCapture> captures, String desc, boolean isStatic, boolean descriptorProven) {
        Type[] args = Type.getArgumentTypes(desc);
        for (ArgumentCapture capture : captures) {
            // An ordinal or slot counts the mod's own arguments, which match the host's only where the selector names its
            // descriptor; a type alone picks the one argument of that type whatever the order.
            if ((capture.ordinal() >= 0 || capture.index() >= 0) && !descriptorProven) return false;
            List<Integer> slots = new ArrayList<>();
            int slot = isStatic ? 0 : 1;
            for (Type arg : args) {
                if (arg.equals(capture.type())) slots.add(slot);
                slot += arg.getSize();
            }
            boolean picked = capture.index() >= 0 ? slots.contains(capture.index())
                    : capture.ordinal() >= 0 ? capture.ordinal() < slots.size() : slots.size() == 1;
            if (!picked) return false;
        }
        return true;
    }

    @SuppressWarnings("unchecked")
    private static List<AnnotationNode>[] nonNull(List<AnnotationNode>[] table) {
        return table == null ? (List<AnnotationNode>[]) new List<?>[0] : table;
    }

    private static Object annotationValue(AnnotationNode annotation, String key) {
        if (annotation.values == null) return null;
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i))) return annotation.values.get(i + 1);
        }
        return null;
    }

    /** The slot each {@code @Local} names now, which a grown call leaves pointing where it did. */
    private static Map<AnnotationNode, Integer> localSlots(MethodNode handler) {
        Map<AnnotationNode, Integer> slots = new IdentityHashMap<>();
        for (List<AnnotationNode>[] table : List.of(nonNull(handler.visibleParameterAnnotations),
                nonNull(handler.invisibleParameterAnnotations))) {
            for (List<AnnotationNode> parameter : table) {
                if (parameter == null) continue;
                for (AnnotationNode annotation : parameter) {
                    if (LOCAL.equals(annotation.desc) && annotationValue(annotation, "index") instanceof Integer index) {
                        slots.put(annotation, index);
                    }
                }
            }
        }
        return slots;
    }

    /** Plans the body change for a handler about to gain {@code inserts}, or null when its body may not hand every argument on. */
    static Plan plan(MethodNode handler, String injectorDesc, String owner, String name, String oldDesc, String newDesc,
            int receiverOffset, List<MixinHandlerResignature.ParamInsert> inserts) {
        return plan(null, handler, injectorDesc, owner, name, oldDesc, newDesc, receiverOffset, inserts);
    }

    /** As above, also following an Operation the handler hands to one of the mixin class's own lambdas or helpers. */
    static Plan plan(ClassNode mixin, MethodNode handler, String injectorDesc, String owner, String name, String oldDesc,
            String newDesc, int receiverOffset, List<MixinHandlerResignature.ParamInsert> inserts) {
        // A condition handler only answers whether the call runs; MixinExtras makes the call with the new arguments.
        // Its old point names a call the host no longer makes, so the repair is what first lets its code run.
        if (WRAP_WITH_CONDITION.contains(injectorDesc)) {
            return new Plan(inserts, receiverOffset, newDesc, List.of(), List.of(), List.of(), List.of(), true,
                    localSlots(handler));
        }
        boolean wrap = WRAP_OPERATION.equals(injectorDesc);
        if (!wrap && !REDIRECT.equals(injectorDesc)) return null;
        int oldCount = Type.getArgumentTypes(oldDesc).length;
        // Inserts are handler parameter positions, as insertRawParams takes them; each must fall among the call's arguments.
        for (MixinHandlerResignature.ParamInsert insert : inserts) {
            int callIndex = insert.paramIndex() - receiverOffset;
            if (callIndex < 0 || callIndex > oldCount) return null;
        }

        // The handler's own calls of the old method (a redirect's pass-through, or a direct call in a wrap) get the new arguments.
        List<MethodInsnNode> ownCalls = new ArrayList<>();
        List<List<AbstractInsnNode>> defaults = new ArrayList<>();
        for (AbstractInsnNode insn : handler.instructions) {
            // A point without an owner names the method by its name and descriptor alone.
            if (!(insn instanceof MethodInsnNode call) || (owner != null && !call.owner.equals(owner)) || !call.name.equals(name)) {
                continue;
            }
            if (call.desc.equals(oldDesc)) ownCalls.add(call);
            // The mod was built before the call grew, so a call to the new method is a class pass's, which passed a default
            // for each new argument (null for Carpet's breaking entity); the handler holds the real value.
            List<AbstractInsnNode> appended = call.desc.equals(newDesc) ? appendedDefaults(call, inserts, receiverOffset, oldCount)
                    : null;
            if (appended != null) defaults.add(appended);
        }
        if (!wrap) {
            return new Plan(inserts, receiverOffset, newDesc, ownCalls, List.of(), defaults, List.of(), false,
                    localSlots(handler));
        }

        // A wrap hands the call its arguments in the array it gives Operation.call, which must grow with them.
        int oldSize = receiverOffset + oldCount;
        OperationUses uses = operationUses(mixin, handler, operationSlot(handler, oldSize), oldSize);
        if (uses == null) return null;
        // A lambda or helper that gets the Operation builds its own array, which grows the same way.
        List<Handoff> handoffs = new ArrayList<>();
        for (Map.Entry<AbstractInsnNode, Integer> handoff : uses.handoffs.entrySet()) {
            Handoff followed = followHandoff(mixin, handler, handoff.getKey(), handoff.getValue(), owner, name, oldSize);
            if (followed == null) return null;
            handoffs.add(followed);
        }
        // Such a handler kept its old point before, which found nothing, so its class must link before it runs.
        return new Plan(inserts, receiverOffset, newDesc, ownCalls, uses.arrays, defaults, handoffs, !handoffs.isEmpty(),
                localSlots(handler));
    }

    /** The default constants pushed right before {@code call} for every inserted argument when all of them come last, or null. */
    private static List<AbstractInsnNode> appendedDefaults(MethodInsnNode call, List<MixinHandlerResignature.ParamInsert> inserts,
            int receiverOffset, int oldCount) {
        List<MixinHandlerResignature.ParamInsert> sorted = new ArrayList<>(inserts);
        sorted.sort(Comparator.comparingInt(MixinHandlerResignature.ParamInsert::paramIndex));
        List<AbstractInsnNode> pushes = new ArrayList<>();
        AbstractInsnNode insn = call.getPrevious();
        for (int k = sorted.size() - 1; k >= 0; k--) {
            if (sorted.get(k).paramIndex() - receiverOffset != oldCount) return null;
            while (insn != null && insn.getOpcode() < 0) insn = insn.getPrevious();
            if (insn == null || insn.getOpcode() != defaultOpcode(Type.getType(sorted.get(k).typeDescriptor()))) return null;
            pushes.add(0, insn);
            insn = insn.getPrevious();
        }
        return pushes;
    }

    /** The constant a class pass pushes for a new argument of this type: null, or a zero. */
    private static int defaultOpcode(Type type) {
        return switch (type.getSort()) {
            case Type.BOOLEAN, Type.BYTE, Type.CHAR, Type.SHORT, Type.INT -> Opcodes.ICONST_0;
            case Type.LONG -> Opcodes.LCONST_0;
            case Type.FLOAT -> Opcodes.FCONST_0;
            case Type.DOUBLE -> Opcodes.DCONST_0;
            default -> Opcodes.ACONST_NULL;
        };
    }

    /** The rewrite of one array given to {@code Operation.call}: its size constant and each element's index constant. */
    private record ArrayRewrite(MethodInsnNode call, AbstractInsnNode size, Map<AbstractInsnNode, Integer> indices) {}

    /** A lambda or helper of the mixin class the handler hands its Operation to, at {@code site}, with the arrays it builds. */
    private record Handoff(AbstractInsnNode site, MethodNode target, int firstNewParameter, List<ArrayRewrite> arrays) {}

    /** The Operation.call arrays one method builds, and where it hands the Operation on, with that argument's index. */
    private record OperationUses(List<ArrayRewrite> arrays, Map<AbstractInsnNode, Integer> handoffs) {}

    /** The body changes of one handler, found before its parameters change and applied right after. */
    static final class Plan {
        private final List<MixinHandlerResignature.ParamInsert> inserts;
        private final int receiverOffset;
        private final String newDesc;
        private final List<MethodInsnNode> ownCalls;
        private final List<ArrayRewrite> arrays;
        private final List<List<AbstractInsnNode>> defaults;
        private final List<Handoff> handoffs;
        private final boolean wakesHandler;
        private final Map<AnnotationNode, Integer> localSlots;

        private Plan(List<MixinHandlerResignature.ParamInsert> inserts, int receiverOffset, String newDesc,
                List<MethodInsnNode> ownCalls, List<ArrayRewrite> arrays, List<List<AbstractInsnNode>> defaults,
                List<Handoff> handoffs, boolean wakesHandler, Map<AnnotationNode, Integer> localSlots) {
            List<MixinHandlerResignature.ParamInsert> sorted = new ArrayList<>(inserts);
            // insertRawParams keeps inserts at one position in their given order, so a stable sort matches it.
            sorted.sort(Comparator.comparingInt(MixinHandlerResignature.ParamInsert::paramIndex));
            this.inserts = List.copyOf(sorted);
            this.receiverOffset = receiverOffset;
            this.newDesc = newDesc;
            this.ownCalls = List.copyOf(ownCalls);
            this.arrays = List.copyOf(arrays);
            this.defaults = List.copyOf(defaults);
            this.handoffs = List.copyOf(handoffs);
            this.wakesHandler = wakesHandler;
            this.localSlots = localSlots;
        }

        /** Whether the handler's point found nothing before this repair, so its code first runs once the repair applies. */
        boolean wakesHandler() {
            return wakesHandler;
        }

        /** The same plan for a handler whose point found nothing before, so the class's links are checked before it runs. */
        Plan waking() {
            return new Plan(inserts, receiverOffset, newDesc, ownCalls, arrays, defaults, handoffs, true, localSlots);
        }

        /** Applies the plan to a handler whose parameters {@code insertRawParams} has just inserted. */
        void apply(MethodNode handler) {
            // insertRawParams moved each @Local slot for an injected method that grew, but here only the call grew.
            for (Map.Entry<AnnotationNode, Integer> local : localSlots.entrySet()) {
                List<Object> values = local.getKey().values;
                for (int i = 0; i + 1 < values.size(); i += 2) if ("index".equals(values.get(i))) values.set(i + 1, local.getValue());
            }
            Type[] args = Type.getArgumentTypes(handler.desc);
            int[] slots = new int[args.length];
            int slot = (handler.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
            for (int i = 0; i < args.length; i++) {
                slots[i] = slot;
                slot += args[i].getSize();
            }
            // Inserted parameter k now sits at its old position plus the k inserts before it.
            int[] positions = new int[inserts.size()];
            Type[] types = new Type[inserts.size()];
            int[] valueSlots = new int[inserts.size()];
            for (int k = 0; k < inserts.size(); k++) {
                positions[k] = inserts.get(k).paramIndex() + k;
                types[k] = args[positions[k]];
                valueSlots[k] = slots[positions[k]];
            }

            growArrays(handler, arrays, positions, types, valueSlots);
            for (MethodInsnNode call : ownCalls) forwardOwnCall(handler, call, args, slots, positions);
            for (List<AbstractInsnNode> pushes : defaults) {
                for (int k = 0; k < pushes.size(); k++) {
                    handler.instructions.set(pushes.get(k), new VarInsnNode(args[positions[k]].getOpcode(Opcodes.ILOAD), slots[positions[k]]));
                }
            }
            for (Handoff handoff : handoffs) handOn(handler, handoff, positions, types, valueSlots);
        }

        /** Grows each array to the new count: old elements move along, and the new values go in last, right before the call. */
        private void growArrays(MethodNode method, List<ArrayRewrite> rewrites, int[] positions, Type[] types, int[] valueSlots) {
            for (ArrayRewrite array : rewrites) {
                int oldSize = constantValue(array.size());
                method.instructions.set(array.size(), push(oldSize + inserts.size()));
                for (Map.Entry<AbstractInsnNode, Integer> index : array.indices().entrySet()) {
                    method.instructions.set(index.getKey(), push(index.getValue() + insertsAtOrBefore(index.getValue())));
                }
                InsnList stores = new InsnList();
                for (int k = 0; k < inserts.size(); k++) {
                    stores.add(new InsnNode(Opcodes.DUP));
                    stores.add(push(positions[k]));
                    stores.add(new VarInsnNode(types[k].getOpcode(Opcodes.ILOAD), valueSlots[k]));
                    box(stores, types[k]);
                    stores.add(new InsnNode(Opcodes.AASTORE));
                }
                method.instructions.insertBefore(array.call(), stores);
            }
        }

        /** Passes the new values on to a lambda or helper as extra trailing captures or arguments, and grows its arrays. */
        private void handOn(MethodNode handler, Handoff handoff, int[] positions, Type[] types, int[] valueSlots) {
            // The values go on the stack last, right before the lambda is made or the helper called.
            InsnList loads = new InsnList();
            for (int k = 0; k < types.length; k++) loads.add(new VarInsnNode(types[k].getOpcode(Opcodes.ILOAD), valueSlots[k]));
            handler.instructions.insertBefore(handoff.site(), loads);
            List<MixinHandlerResignature.ParamInsert> added = new ArrayList<>();
            for (Type type : types) added.add(new MixinHandlerResignature.ParamInsert(handoff.firstNewParameter(), type.getDescriptor()));
            MethodNode target = handoff.target();
            MixinHandlerResignature.insertRawParams(target, added);
            if (handoff.site() instanceof InvokeDynamicInsnNode lambda) {
                lambda.desc = withAppended(lambda.desc, types);
                Handle impl = (Handle) lambda.bsmArgs[1];
                lambda.bsmArgs[1] = new Handle(impl.getTag(), impl.getOwner(), impl.getName(), target.desc, impl.isInterface());
            } else {
                ((MethodInsnNode) handoff.site()).desc = target.desc;
            }
            // Inside, the values sit in the new parameters.
            Type[] targetArgs = Type.getArgumentTypes(target.desc);
            int slot = (target.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
            int[] targetSlots = new int[types.length];
            for (int i = 0; i < targetArgs.length; i++) {
                int k = i - handoff.firstNewParameter();
                if (k >= 0 && k < types.length) targetSlots[k] = slot;
                slot += targetArgs[i].getSize();
            }
            growArrays(target, handoff.arrays(), positions, types, targetSlots);
        }

        /** How many inserts land at handler position {@code index} or before it, which moves an old argument along. */
        private int insertsAtOrBefore(int index) {
            int count = 0;
            for (MixinHandlerResignature.ParamInsert insert : inserts) if (insert.paramIndex() <= index) count++;
            return count;
        }

        /** Gives one of the handler's own calls of the old method the inserted parameters at their new places. */
        private void forwardOwnCall(MethodNode handler, MethodInsnNode call, Type[] args, int[] slots, int[] positions) {
            Type[] oldArgs = Type.getArgumentTypes(call.desc);
            int first = inserts.get(0).paramIndex() - receiverOffset;
            InsnList before = new InsnList();
            // Arguments after the first insert come off the stack into fresh locals, so the new ones can go between them.
            int[] spills = new int[oldArgs.length];
            int fresh = handler.maxLocals;
            for (int i = oldArgs.length - 1; i >= first; i--) {
                spills[i] = fresh;
                fresh += oldArgs[i].getSize();
                before.add(new VarInsnNode(oldArgs[i].getOpcode(Opcodes.ISTORE), spills[i]));
            }
            for (int i = first; i <= oldArgs.length; i++) {
                for (int k = 0; k < inserts.size(); k++) {
                    if (inserts.get(k).paramIndex() - receiverOffset != i) continue;
                    before.add(new VarInsnNode(args[positions[k]].getOpcode(Opcodes.ILOAD), slots[positions[k]]));
                }
                if (i < oldArgs.length) before.add(new VarInsnNode(oldArgs[i].getOpcode(Opcodes.ILOAD), spills[i]));
            }
            handler.instructions.insertBefore(call, before);
            handler.maxLocals = fresh;
            call.desc = newDesc;
        }
    }

    /** A method descriptor with {@code added} after its arguments. */
    private static String withAppended(String desc, Type[] added) {
        List<Type> args = new ArrayList<>(Arrays.asList(Type.getArgumentTypes(desc)));
        args.addAll(Arrays.asList(added));
        return Type.getMethodDescriptor(Type.getReturnType(desc), args.toArray(new Type[0]));
    }

    /** The local slot of the handler's Operation, which follows the call's mirrored arguments, or -1. */
    private static int operationSlot(MethodNode handler, int oldSize) {
        Type[] args = Type.getArgumentTypes(handler.desc);
        int slot = (handler.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
        for (int i = 0; i < args.length; i++) {
            if (i == oldSize && args[i].getSort() == Type.OBJECT && args[i].getInternalName().equals(OPERATION)) return slot;
            slot += args[i].getSize();
        }
        return -1;
    }

    /** Follows an Operation handed to a lambda or helper of the mixin class, or null when that cannot be shown safe. */
    private static Handoff followHandoff(ClassNode mixin, MethodNode handler, AbstractInsnNode site, int argument, String owner,
            String name, int oldSize) {
        Handle lambda = site instanceof InvokeDynamicInsnNode indy ? lambdaImpl(indy) : null;
        String targetName = lambda != null ? lambda.getName() : ((MethodInsnNode) site).name;
        String targetDesc = lambda != null ? lambda.getDesc() : ((MethodInsnNode) site).desc;
        MethodNode target = null;
        for (MethodNode method : mixin.methods) if (method.name.equals(targetName) && method.desc.equals(targetDesc)) target = method;
        // Only a private method no Mixin annotation makes a handler, named nowhere else in the class, may change its parameters.
        if (target == null || target == handler || (target.access & Opcodes.ACC_PRIVATE) == 0 || target.instructions == null
                || isAnnotatedByMixin(target) || references(mixin, targetName, targetDesc) != 1) {
            return null;
        }
        boolean isStatic = (target.access & Opcodes.ACC_STATIC) != 0;
        // A lambda's captures come first in its method, and an instance call or instance lambda passes the receiver first.
        boolean receiverFirst = lambda != null ? !isStatic : site.getOpcode() != Opcodes.INVOKESTATIC;
        int parameter = argument - (receiverFirst ? 1 : 0);
        Type[] targetArgs = Type.getArgumentTypes(target.desc);
        if (parameter < 0 || parameter >= targetArgs.length) return null;
        int slot = isStatic ? 0 : 1;
        for (int i = 0; i < parameter; i++) slot += targetArgs[i].getSize();
        // A direct call of the old method in there would need forwarding too, which only the handler gets.
        for (AbstractInsnNode insn : target.instructions) {
            if (insn instanceof MethodInsnNode call && call.name.equals(name) && (owner == null || call.owner.equals(owner))) return null;
        }
        // One step only: the lambda or helper may not hand the Operation on again.
        OperationUses uses = operationUses(null, target, slot, oldSize);
        if (uses == null || !uses.handoffs.isEmpty()) return null;
        int captures = lambda != null ? Type.getArgumentTypes(((InvokeDynamicInsnNode) site).desc).length - (receiverFirst ? 1 : 0)
                : targetArgs.length;
        return new Handoff(site, target, captures, uses.arrays);
    }

    /** The implementation method of a lambda made by {@code LambdaMetafactory}, or null for any other call site. */
    private static Handle lambdaImpl(InvokeDynamicInsnNode indy) {
        if (!LAMBDA_FACTORY.equals(indy.bsm.getOwner()) || indy.bsmArgs.length < 3 || !(indy.bsmArgs[1] instanceof Handle impl)) {
            return null;
        }
        return impl;
    }

    /** Whether a Mixin or MixinExtras annotation other than {@code @Unique} sits on the method, making it a handler or shadow. */
    private static boolean isAnnotatedByMixin(MethodNode method) {
        for (List<AnnotationNode> annotations : Arrays.asList(method.visibleAnnotations, method.invisibleAnnotations)) {
            if (annotations == null) continue;
            for (AnnotationNode annotation : annotations) {
                // A @Unique helper only keeps its name apart from the target's, so it may be followed like any other.
                if (annotation.desc.equals("Lorg/spongepowered/asm/mixin/Unique;")) continue;
                if (annotation.desc.startsWith("Lorg/spongepowered/") || annotation.desc.startsWith("Lcom/llamalad7/")) return true;
            }
        }
        return false;
    }

    /** How many instructions in the class name its method {@code name desc}, by a call or a method handle. */
    private static int references(ClassNode mixin, String name, String desc) {
        int count = 0;
        for (MethodNode method : mixin.methods) {
            if (method.instructions == null) continue;
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call && call.owner.equals(mixin.name) && call.name.equals(name) && call.desc.equals(desc)) {
                    count++;
                } else if (insn instanceof InvokeDynamicInsnNode indy) {
                    for (Object arg : indy.bsmArgs) if (namesMethod(arg, mixin.name, name, desc)) count++;
                } else if (insn instanceof LdcInsnNode ldc && namesMethod(ldc.cst, mixin.name, name, desc)) {
                    count++;
                }
            }
        }
        return count;
    }

    private static boolean namesMethod(Object constant, String owner, String name, String desc) {
        return constant instanceof Handle handle && handle.getOwner().equals(owner) && handle.getName().equals(name)
                && handle.getDesc().equals(desc);
    }

    /** The method's Operation.call arrays and its handoffs of the Operation, or null when it goes anywhere unsafe. */
    private static OperationUses operationUses(ClassNode mixin, MethodNode method, int operationSlot, int oldSize) {
        if (operationSlot < 0) return null;
        // Without a mixin class every handoff to a lambda or helper is refused.
        ArrayUses uses = new ArrayUses(operationSlot, mixin == null ? null : mixin.name);
        try {
            new Analyzer<>(uses).analyze("java/lang/Object", method);
        } catch (AnalyzerException e) {
            return null;
        }
        // An Operation that leaves the method any other way (a field, a return, another class) would be called with the old count.
        if (!uses.safe) return null;

        List<ArrayRewrite> rewrites = new ArrayList<>();
        for (Map.Entry<MethodInsnNode, AbstractInsnNode> entry : uses.callArrays.entrySet()) {
            // Each array must be built right there as new Object[size], used by this one call, with one constant index per argument.
            AbstractInsnNode array = entry.getValue();
            if (array == null || uses.badArrays.contains(array)) return null;
            if (uses.arrayCalls.getOrDefault(array, Set.of()).size() != 1) return null;
            // The size is a constant pushed right before the array, so changing it changes nothing else.
            AbstractInsnNode size = uses.arraySizes.get(array);
            if (size == null || nextReal(size) != array || constantValue(size) != oldSize) return null;
            Map<AbstractInsnNode, Integer> indices = new HashMap<>();
            Set<Integer> seen = new HashSet<>();
            for (AbstractInsnNode index : uses.arrayStores.getOrDefault(array, Map.of()).values()) {
                int value = constantValue(index);
                if (value < 0 || value >= oldSize || !seen.add(value) || isCopy(nextReal(index))) return null;
                indices.put(index, value);
            }
            // Every argument is stored once, so the call sees exactly the old arguments.
            if (seen.size() != oldSize) return null;
            rewrites.add(new ArrayRewrite(entry.getKey(), size, indices));
        }
        return new OperationUses(rewrites, uses.handoffs);
    }

    /** Follows the Operation parameter and every Object array built in the handler to the code that consumes them. */
    private static final class ArrayUses extends SourceInterpreter {
        private final int operationSlot;
        /** The mixin class whose own lambdas and helpers may receive the Operation, or null when none may. */
        private final String mixinClass;
        boolean safe = true;
        final Map<AbstractInsnNode, Integer> handoffs = new IdentityHashMap<>();
        final Map<MethodInsnNode, AbstractInsnNode> callArrays = new IdentityHashMap<>();
        final Map<AbstractInsnNode, Set<MethodInsnNode>> arrayCalls = new IdentityHashMap<>();
        final Map<AbstractInsnNode, AbstractInsnNode> arraySizes = new IdentityHashMap<>();
        final Map<AbstractInsnNode, Map<AbstractInsnNode, AbstractInsnNode>> arrayStores = new IdentityHashMap<>();
        final Set<AbstractInsnNode> badArrays = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        /** A dup of an array stands for the array it copied. */
        private final Map<AbstractInsnNode, AbstractInsnNode> copies = new IdentityHashMap<>();

        ArrayUses(int operationSlot, String mixinClass) {
            super(Opcodes.ASM9);
            this.operationSlot = operationSlot;
            this.mixinClass = mixinClass;
        }

        @Override
        public SourceValue copyOperation(AbstractInsnNode insn, SourceValue value) {
            AbstractInsnNode array = arrayOf(value);
            boolean load = insn instanceof VarInsnNode var && var.getOpcode() >= Opcodes.ILOAD && var.getOpcode() <= Opcodes.ALOAD;
            if (insn.getOpcode() == Opcodes.DUP && array != null) {
                copies.put(insn, array);
            } else if (array != null) {
                // Stored in a local or moved under another value, the array could be read where this pass cannot see.
                badArrays.add(array);
            }
            if (!load && fromOperation(value)) safe = false;
            if (insn instanceof VarInsnNode var && var.getOpcode() == Opcodes.ASTORE && var.var == operationSlot) safe = false;
            return super.copyOperation(insn, value);
        }

        @Override
        public SourceValue unaryOperation(AbstractInsnNode insn, SourceValue value) {
            if (fromOperation(value)) safe = false;
            markBad(value);
            if (insn instanceof TypeInsnNode type && type.getOpcode() == Opcodes.ANEWARRAY && type.desc.equals("java/lang/Object")) {
                arraySizes.put(insn, value.insns.size() == 1 ? value.insns.iterator().next() : null);
            }
            return super.unaryOperation(insn, value);
        }

        @Override
        public SourceValue binaryOperation(AbstractInsnNode insn, SourceValue value1, SourceValue value2) {
            if (fromOperation(value1) || fromOperation(value2)) safe = false;
            markBad(value1);
            markBad(value2);
            return super.binaryOperation(insn, value1, value2);
        }

        @Override
        public SourceValue ternaryOperation(AbstractInsnNode insn, SourceValue array, SourceValue index, SourceValue value) {
            if (fromOperation(array) || fromOperation(index) || fromOperation(value)) safe = false;
            AbstractInsnNode stored = arrayOf(array);
            if (insn.getOpcode() == Opcodes.AASTORE && stored != null) {
                // An element store with one constant index; anything else hides which argument goes where.
                AbstractInsnNode constant = index.insns.size() == 1 ? index.insns.iterator().next() : null;
                if (constant == null || constantValue(constant) < 0) badArrays.add(stored);
                else arrayStores.computeIfAbsent(stored, key -> new IdentityHashMap<>()).put(insn, constant);
            } else {
                markBad(array);
            }
            markBad(index);
            markBad(value);
            return super.ternaryOperation(insn, array, index, value);
        }

        @Override
        public SourceValue naryOperation(AbstractInsnNode insn, List<? extends SourceValue> values) {
            boolean operationCall = insn instanceof MethodInsnNode method && method.owner.equals(OPERATION)
                    && method.name.equals("call") && method.desc.equals(OPERATION_CALL);
            if (operationCall) {
                // Only the handler's own Operation may be called, with an array built in the handler.
                AbstractInsnNode array = arrayOf(values.get(1));
                if (!fromOperation(values.get(0)) || array == null) safe = false;
                callArrays.put((MethodInsnNode) insn, array);
                if (array != null) arrayCalls.computeIfAbsent(array, key -> new HashSet<>()).add((MethodInsnNode) insn);
            }
            int handoff = operationCall ? -1 : handoffArgument(insn, values);
            for (int i = 0; i < values.size(); i++) {
                if ((operationCall && i <= 1) || i == handoff) continue;
                if (fromOperation(values.get(i))) safe = false;
                markBad(values.get(i));
            }
            return super.naryOperation(insn, values);
        }

        /** The one argument by which this call hands the Operation to a lambda or helper of the mixin class, or -1. */
        private int handoffArgument(AbstractInsnNode insn, List<? extends SourceValue> values) {
            boolean own = mixinClass != null && (insn instanceof InvokeDynamicInsnNode indy
                    ? lambdaImpl(indy) != null && lambdaImpl(indy).getOwner().equals(mixinClass)
                    : insn instanceof MethodInsnNode call && call.owner.equals(mixinClass));
            if (!own) return -1;
            int found = -1;
            for (int i = 0; i < values.size(); i++) {
                if (!fromOperation(values.get(i))) continue;
                // The same Operation twice in one call would need two parameters followed, so it stays unsafe.
                if (found >= 0) return -1;
                found = i;
            }
            if (found >= 0) handoffs.put(insn, found);
            return found;
        }

        @Override
        public void returnOperation(AbstractInsnNode insn, SourceValue value, SourceValue expected) {
            if (fromOperation(value)) safe = false;
            markBad(value);
            super.returnOperation(insn, value, expected);
        }

        private boolean fromOperation(SourceValue value) {
            for (AbstractInsnNode source : value.insns) {
                if (source instanceof VarInsnNode var && var.getOpcode() == Opcodes.ALOAD && var.var == operationSlot) return true;
            }
            return false;
        }

        /** The one Object array a value is, or null; a value that is an array only on some paths spoils that array. */
        private AbstractInsnNode arrayOf(SourceValue value) {
            AbstractInsnNode found = null;
            boolean other = false;
            for (AbstractInsnNode source : value.insns) {
                AbstractInsnNode array = copies.getOrDefault(source, arraySizes.containsKey(source) ? source : null);
                if (array == null) {
                    other = true;
                } else if (found == null || found == array) {
                    found = array;
                } else {
                    badArrays.add(array);
                    badArrays.add(found);
                }
            }
            if (found != null && other) {
                badArrays.add(found);
                return null;
            }
            return found;
        }

        private void markBad(SourceValue value) {
            AbstractInsnNode array = arrayOf(value);
            if (array != null) badArrays.add(array);
        }
    }

    /** The value of an int constant instruction, or -1 when it is not one. */
    static int constantValue(AbstractInsnNode insn) {
        if (insn == null) return -1;
        int opcode = insn.getOpcode();
        if (opcode >= Opcodes.ICONST_0 && opcode <= Opcodes.ICONST_5) return opcode - Opcodes.ICONST_0;
        if (insn instanceof IntInsnNode push && (opcode == Opcodes.BIPUSH || opcode == Opcodes.SIPUSH)) return push.operand;
        if (insn instanceof LdcInsnNode ldc && ldc.cst instanceof Integer value) return value;
        return -1;
    }

    private static AbstractInsnNode push(int value) {
        if (value >= 0 && value <= 5) return new InsnNode(Opcodes.ICONST_0 + value);
        return new IntInsnNode(value <= Byte.MAX_VALUE ? Opcodes.BIPUSH : Opcodes.SIPUSH, value);
    }

    /** Boxes a primitive on the stack the way javac does for an Object array element. */
    private static void box(InsnList list, Type type) {
        String boxed = switch (type.getSort()) {
            case Type.BOOLEAN -> "java/lang/Boolean";
            case Type.BYTE -> "java/lang/Byte";
            case Type.CHAR -> "java/lang/Character";
            case Type.SHORT -> "java/lang/Short";
            case Type.INT -> "java/lang/Integer";
            case Type.LONG -> "java/lang/Long";
            case Type.FLOAT -> "java/lang/Float";
            case Type.DOUBLE -> "java/lang/Double";
            default -> null;
        };
        if (boxed == null) return;
        list.add(new MethodInsnNode(Opcodes.INVOKESTATIC, boxed, "valueOf",
                "(" + type.getDescriptor() + ")L" + boxed + ";", false));
    }

    /** Whether an instruction copies or swaps stack values, which would let a constant reach more than one place. */
    private static boolean isCopy(AbstractInsnNode insn) {
        int opcode = insn == null ? -1 : insn.getOpcode();
        return opcode >= Opcodes.DUP && opcode <= Opcodes.SWAP;
    }

    private static AbstractInsnNode nextReal(AbstractInsnNode insn) {
        AbstractInsnNode next = insn.getNext();
        while (next != null && next.getOpcode() < 0) next = next.getNext();
        return next;
    }
}
