/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.IntInsnNode;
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

    private MixinForwardedArguments() {}

    /** Whether a handler of this injector receives the wrapped call's arguments, so a grown call can retype it. */
    static boolean mirrorsCall(String injectorDesc) {
        return REDIRECT.equals(injectorDesc) || WRAP_OPERATION.equals(injectorDesc) || WRAP_WITH_CONDITION.contains(injectorDesc);
    }

    /** Plans the body change for a handler about to gain {@code inserts}, or null when its body may not hand every argument on. */
    static Plan plan(MethodNode handler, String injectorDesc, String owner, String name, String oldDesc, String newDesc,
            int receiverOffset, List<MixinHandlerResignature.ParamInsert> inserts) {
        // A condition handler only answers whether the call runs; MixinExtras makes the call with the new arguments.
        // Its old point names a call the host no longer makes, so the repair is what first lets its code run.
        if (WRAP_WITH_CONDITION.contains(injectorDesc)) {
            return new Plan(inserts, receiverOffset, newDesc, List.of(), List.of(), List.of(), true);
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
        if (!wrap) return new Plan(inserts, receiverOffset, newDesc, ownCalls, List.of(), defaults, false);

        // A wrap hands the call its arguments in the array it gives Operation.call, which must grow with them.
        List<ArrayRewrite> arrays = operationArrays(handler, receiverOffset + oldCount);
        return arrays == null ? null : new Plan(inserts, receiverOffset, newDesc, ownCalls, arrays, defaults, false);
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

    /** The body changes of one handler, found before its parameters change and applied right after. */
    static final class Plan {
        private final List<MixinHandlerResignature.ParamInsert> inserts;
        private final int receiverOffset;
        private final String newDesc;
        private final List<MethodInsnNode> ownCalls;
        private final List<ArrayRewrite> arrays;
        private final List<List<AbstractInsnNode>> defaults;
        private final boolean wakesHandler;

        private Plan(List<MixinHandlerResignature.ParamInsert> inserts, int receiverOffset, String newDesc,
                List<MethodInsnNode> ownCalls, List<ArrayRewrite> arrays, List<List<AbstractInsnNode>> defaults,
                boolean wakesHandler) {
            List<MixinHandlerResignature.ParamInsert> sorted = new ArrayList<>(inserts);
            // insertRawParams keeps inserts at one position in their given order, so a stable sort matches it.
            sorted.sort(Comparator.comparingInt(MixinHandlerResignature.ParamInsert::paramIndex));
            this.inserts = List.copyOf(sorted);
            this.receiverOffset = receiverOffset;
            this.newDesc = newDesc;
            this.ownCalls = List.copyOf(ownCalls);
            this.arrays = List.copyOf(arrays);
            this.defaults = List.copyOf(defaults);
            this.wakesHandler = wakesHandler;
        }

        /** Whether the handler's point found nothing before this repair, so its code first runs once the repair applies. */
        boolean wakesHandler() {
            return wakesHandler;
        }

        /** Applies the plan to a handler whose parameters {@code insertRawParams} has just inserted. */
        void apply(MethodNode handler) {
            Type[] args = Type.getArgumentTypes(handler.desc);
            int[] slots = new int[args.length];
            int slot = (handler.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
            for (int i = 0; i < args.length; i++) {
                slots[i] = slot;
                slot += args[i].getSize();
            }
            // Inserted parameter k now sits at its old position plus the k inserts before it.
            int[] positions = new int[inserts.size()];
            for (int k = 0; k < inserts.size(); k++) positions[k] = inserts.get(k).paramIndex() + k;

            for (ArrayRewrite array : arrays) {
                int oldSize = constantValue(array.size());
                handler.instructions.set(array.size(), push(oldSize + inserts.size()));
                for (Map.Entry<AbstractInsnNode, Integer> index : array.indices().entrySet()) {
                    handler.instructions.set(index.getKey(), push(index.getValue() + insertsAtOrBefore(index.getValue())));
                }
                // The new values go in last, with the array on top of the stack right before the call.
                InsnList stores = new InsnList();
                for (int k = 0; k < inserts.size(); k++) {
                    stores.add(new InsnNode(Opcodes.DUP));
                    stores.add(push(positions[k]));
                    stores.add(new VarInsnNode(args[positions[k]].getOpcode(Opcodes.ILOAD), slots[positions[k]]));
                    box(stores, args[positions[k]]);
                    stores.add(new InsnNode(Opcodes.AASTORE));
                }
                handler.instructions.insertBefore(array.call(), stores);
            }

            for (MethodInsnNode call : ownCalls) forwardOwnCall(handler, call, args, slots, positions);
            for (List<AbstractInsnNode> pushes : defaults) {
                for (int k = 0; k < pushes.size(); k++) {
                    handler.instructions.set(pushes.get(k), new VarInsnNode(args[positions[k]].getOpcode(Opcodes.ILOAD), slots[positions[k]]));
                }
            }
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

    /** Each {@code Operation.call} in the handler with the array it is given, or null when one cannot be grown safely. */
    private static List<ArrayRewrite> operationArrays(MethodNode handler, int oldSize) {
        Type[] args = Type.getArgumentTypes(handler.desc);
        int slot = (handler.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
        int operationSlot = -1;
        for (int i = 0; i < args.length; i++) {
            if (i == oldSize && args[i].getSort() == Type.OBJECT && args[i].getInternalName().equals(OPERATION)) operationSlot = slot;
            slot += args[i].getSize();
        }
        if (operationSlot < 0) return null;
        ArrayUses uses = new ArrayUses(operationSlot);
        try {
            new Analyzer<>(uses).analyze("java/lang/Object", handler);
        } catch (AnalyzerException e) {
            return null;
        }
        // An Operation that leaves the handler (a lambda, a helper, a field) would be called with the old count.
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
        return rewrites;
    }

    /** Follows the Operation parameter and every Object array built in the handler to the code that consumes them. */
    private static final class ArrayUses extends SourceInterpreter {
        private final int operationSlot;
        boolean safe = true;
        final Map<MethodInsnNode, AbstractInsnNode> callArrays = new IdentityHashMap<>();
        final Map<AbstractInsnNode, Set<MethodInsnNode>> arrayCalls = new IdentityHashMap<>();
        final Map<AbstractInsnNode, AbstractInsnNode> arraySizes = new IdentityHashMap<>();
        final Map<AbstractInsnNode, Map<AbstractInsnNode, AbstractInsnNode>> arrayStores = new IdentityHashMap<>();
        final Set<AbstractInsnNode> badArrays = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        /** A dup of an array stands for the array it copied. */
        private final Map<AbstractInsnNode, AbstractInsnNode> copies = new IdentityHashMap<>();

        ArrayUses(int operationSlot) {
            super(Opcodes.ASM9);
            this.operationSlot = operationSlot;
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
            for (int i = 0; i < values.size(); i++) {
                if (operationCall && i <= 1) continue;
                if (fromOperation(values.get(i))) safe = false;
                markBad(values.get(i));
            }
            return super.naryOperation(insn, values);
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
