/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.util.SafeClassWriter;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.Frame;
import org.objectweb.asm.tree.analysis.Interpreter;
import org.objectweb.asm.tree.analysis.Value;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Converts values whose 26.4 type no longer is the type 26.3 code uses them as, where the code uses them. */
public final class LegacyRetypedValues264 {

    public static final String FLAG = "legacy-retyped-values-264";

    private static final Logger LOGGER = LoggerFactory.getLogger("Retromod");
    private static final String ARGS = "net/minecraft/commands/arguments/";
    private static final String ARGUMENT_TYPE = "com/mojang/brigadier/arguments/ArgumentType";
    private static final String SERIALIZABLE = ARGS + "SerializableArgument";
    private static final String BUILD_CONTEXT = "Lnet/minecraft/commands/CommandBuildContext;";
    private static final String PLACEMENT = "net/minecraft/world/level/levelgen/placement/PlacementContext";
    private static final String ANCHOR_CONTEXT = "net/minecraft/world/level/levelgen/VerticalAnchor$Context";

    // Each call that answers 26.4's brigadier wrapper where 26.3 answered the argument class, as "owner name desc", to that class.
    static final Map<String, String> OLD_CLASSES = oldClasses();

    /** How a value of a type is turned into the type 26.3 code hands it on as, which it no longer is on 26.4. */
    record HandOn(String to, int opcode, String owner, String name, String desc, boolean itf) {
        MethodInsnNode call() {
            return new MethodInsnNode(opcode, owner, name, desc, itf);
        }
    }

    private static final HandOn TO_BRIGADIER = new HandOn(ARGUMENT_TYPE, Opcodes.INVOKEINTERFACE, SERIALIZABLE, "toBrigadier",
            "()L" + ARGUMENT_TYPE + ";", true);
    // An old argument class is no brigadier type on 26.4, and a placement context no longer is the anchors' context.
    static final Map<String, HandOn> HAND_ONS = handOns();
    private static final byte[][] MARKERS = {("L" + ARGUMENT_TYPE + ";").getBytes(StandardCharsets.ISO_8859_1),
            PLACEMENT.getBytes(StandardCharsets.ISO_8859_1)};

    private LegacyRetypedValues264() {}

    /** Turns the pass on; the 26.4 shims call this next to the redirects that retype these values. */
    public static void register(RetromodTransformer t) {
        t.enablePostProcess(FLAG);
    }

    private static Map<String, String> oldClasses() {
        Map<String, String> classes = new HashMap<>();
        String wrapper = "L" + ARGUMENT_TYPE + ";";
        for (String[] factory : LegacyMembers264.ARGUMENT_FACTORIES) {
            String params = factory[2].substring(0, factory[2].indexOf(')') + 1);
            classes.put(ARGS + factory[0] + " " + factory[1] + " " + params + wrapper, Type.getReturnType(factory[2]).getInternalName());
        }
        classes.put(ARGS + "TimeArgument unboundedTime ()" + wrapper, ARGS + "TimeArgument");
        // The factories that lost their build context go through Retromod's helper, which still takes it.
        for (String[] factory : LegacyCommandCalls264.CONTEXT_FACTORIES) {
            classes.put(LegacyCommandCalls264.HELPER + " " + factory[1] + " (" + BUILD_CONTEXT + factory[2] + ")" + wrapper, ARGS + factory[3]);
        }
        // The removed key arguments are left out: 26.4 has no class to hand back.
        return Collections.unmodifiableMap(classes);
    }

    private static Map<String, HandOn> handOns() {
        Map<String, HandOn> handOns = new HashMap<>();
        for (String oldClass : OLD_CLASSES.values()) handOns.put(oldClass, TO_BRIGADIER);
        // 26.3's PlacementContext was a WorldGenerationContext; 26.4's record holds the VerticalAnchor.Context instead.
        handOns.put(PLACEMENT, new HandOn(ANCHOR_CONTEXT, Opcodes.INVOKEVIRTUAL, PLACEMENT, "verticalAnchorContext",
                "()L" + ANCHOR_CONTEXT + ";", false));
        return Collections.unmodifiableMap(handOns);
    }

    /** The old class a call's result had, or null when the call is not one of the factories. */
    static String oldClass(AbstractInsnNode insn) {
        if (!(insn instanceof MethodInsnNode call) || call.getOpcode() != Opcodes.INVOKESTATIC) return null;
        // An embedded copy of the helper keeps its own name at the end of its relocated one.
        String owner = call.owner.endsWith("/" + LegacyCommandCalls264.HELPER) ? LegacyCommandCalls264.HELPER : call.owner;
        return OLD_CLASSES.get(owner + " " + call.name + " " + call.desc);
    }

    public static byte[] apply(byte[] classBytes) {
        if (classBytes == null || !mentionsAny(classBytes)) return classBytes;
        ClassNode node = new ClassNode();
        try {
            new ClassReader(classBytes).accept(node, 0);
        } catch (RuntimeException e) {
            return classBytes;
        }
        // The unwrap is a static interface call, which class files from before Java 8 cannot make.
        if ((node.version & 0xFFFF) < Opcodes.V1_8) return classBytes;
        Set<MethodNode> changed = Collections.newSetFromMap(new IdentityHashMap<>());
        for (MethodNode method : node.methods) {
            if (worthAnalyzing(method) && convert(node, method)) changed.add(method);
        }
        if (changed.isEmpty()) return classBytes;
        try {
            return withFramesFor(node, changed);
        } catch (RuntimeException e) {
            LOGGER.debug("[Retromod] Left {} as it was: its frames could not be computed again ({})", node.name, e.toString());
            return classBytes;
        }
    }

    private static boolean mentionsAny(byte[] classBytes) {
        for (byte[] marker : MARKERS) {
            if (StaticFieldIdStamper.containsBytes(classBytes, marker)) return true;
        }
        return false;
    }

    /** Writes the class with frames computed again for the changed methods; the others keep the frames they came with. */
    private static byte[] withFramesFor(ClassNode node, Set<MethodNode> changed) {
        // A converted value can sit in a local across a branch, so its method's frames are computed again.
        ClassWriter computing = new SafeClassWriter(ClassWriter.COMPUTE_FRAMES);
        node.accept(computing);
        ClassNode computed = new ClassNode();
        new ClassReader(computing.toByteArray()).accept(computed, 0);
        for (int i = 0; i < node.methods.size(); i++) {
            if (changed.contains(node.methods.get(i))) node.methods.set(i, computed.methods.get(i));
        }
        ClassWriter writer = new ClassWriter(0);
        node.accept(writer);
        return writer.toByteArray();
    }

    /** Whether the method calls a factory, or names a retyped class and hands something on as what it used to be. */
    private static boolean worthAnalyzing(MethodNode method) {
        boolean handsOn = false, namesRetyped = mentionsRetyped(method.desc);
        for (AbstractInsnNode insn : method.instructions) {
            if (oldClass(insn) != null) return true;
            String desc = insn instanceof MethodInsnNode call ? call.desc : insn instanceof InvokeDynamicInsnNode indy ? indy.desc
                    : insn instanceof FieldInsnNode field ? field.desc : insn instanceof TypeInsnNode type ? "L" + type.desc + ";" : null;
            if (desc == null) continue;
            if (desc.contains("L" + ARGUMENT_TYPE + ";") || desc.contains("L" + ANCHOR_CONTEXT + ";")) handsOn = true;
            if (!namesRetyped && mentionsRetyped(desc)) namesRetyped = true;
        }
        return handsOn && namesRetyped;
    }

    private static boolean mentionsRetyped(String desc) {
        for (String name : HAND_ONS.keySet()) {
            if (desc.contains("L" + name + ";")) return true;
        }
        return false;
    }

    /** One place a factory's result is used, with the type the instruction wants there. */
    private record Use(AbstractInsnNode insn, int depth, Origin value, boolean concrete) {}

    /** One stack slot an instruction reads, and the hand-on its value needs there. */
    private record Conversion(AbstractInsnNode insn, int depth, HandOn handOn) {}

    /** Unwraps factory results used as the old class and converts retyped values where they are handed on. */
    static boolean convert(ClassNode owner, MethodNode method) {
        Frame<Origin>[] frames;
        try {
            frames = new Analyzer<>(new OriginInterpreter()).analyze(owner.name, method);
        } catch (AnalyzerException | RuntimeException e) {
            return false;
        }
        AbstractInsnNode[] insns = method.instructions.toArray();
        List<Use> uses = new ArrayList<>();
        List<Conversion> conversions = new ArrayList<>();
        Map<AbstractInsnNode, AbstractInsnNode> groups = new IdentityHashMap<>();
        for (int i = 0; i < insns.length; i++) {
            Frame<Origin> frame = frames[i];
            if (frame == null) continue;
            for (Map.Entry<Integer, String> wanted : wantedTypes(insns[i], method).entrySet()) {
                int depth = wanted.getKey();
                if (depth >= frame.getStackSize()) continue;
                Origin value = frame.getStack(frame.getStackSize() - 1 - depth);
                if (value.producers.isEmpty()) {
                    // A value the mod keeps as a retyped class, in a field, a parameter or a method's result, is converted
                    // where it is handed on as the type that class used to be.
                    HandOn handOn = value.type == null ? null : HAND_ONS.get(value.type);
                    if (handOn != null && handOn.to.equals(wanted.getValue())) conversions.add(new Conversion(insns[i], depth, handOn));
                    continue;
                }
                // Results that meet in one slot share their fate: all of them are converted or none.
                AbstractInsnNode first = null;
                boolean concrete = false;
                for (AbstractInsnNode producer : value.producers) {
                    if (first == null) first = producer; else union(groups, first, producer);
                    if (wanted.getValue().equals(oldClass(producer))) concrete = true;
                }
                uses.add(new Use(insns[i], depth, value, concrete));
            }
        }
        // A group is converted when one of its uses needs the old class; the verifier rejects the method otherwise.
        Set<AbstractInsnNode> convertedRoots = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Use use : uses) {
            if (use.concrete) convertedRoots.add(find(groups, use.value.producers.iterator().next()));
        }
        for (Use use : uses) {
            if (use.concrete || !convertedRoots.contains(find(groups, use.value.producers.iterator().next()))) continue;
            // Where a converted value is handed on as an argument type, it becomes the wrapper again, as 26.4's factory made it.
            if (!use.value.other) conversions.add(new Conversion(use.insn, use.depth, TO_BRIGADIER));
            else logSkipped(owner, method, "a value that may also be something else");
        }
        boolean changed = !convertedRoots.isEmpty();
        Map<AbstractInsnNode, Set<Integer>> done = new IdentityHashMap<>();
        for (Conversion conversion : conversions) {
            if (!done.computeIfAbsent(conversion.insn, insn -> new HashSet<>()).add(conversion.depth)) continue;
            if (convertAt(method, conversion)) changed = true; else logSkipped(owner, method, "a value below other arguments");
        }
        for (AbstractInsnNode insn : insns) {
            String oldClass = oldClass(insn);
            if (oldClass == null || !convertedRoots.contains(find(groups, insn))) continue;
            InsnList unwrap = new InsnList();
            unwrap.add(new MethodInsnNode(Opcodes.INVOKESTATIC, SERIALIZABLE, "unwrapOrThrow",
                    "(L" + ARGUMENT_TYPE + ";)L" + SERIALIZABLE + ";", true));
            unwrap.add(new TypeInsnNode(Opcodes.CHECKCAST, oldClass));
            method.instructions.insert(insn, unwrap);
        }
        return changed;
    }

    /** Converts the value {@code depth} slots below the top before the instruction reads it; false when it cannot. */
    private static boolean convertAt(MethodNode method, Conversion conversion) {
        AbstractInsnNode insn = conversion.insn;
        if (conversion.depth == 0) {
            method.instructions.insertBefore(insn, conversion.handOn.call());
            return true;
        }
        // Deeper down, the arguments above it wait in fresh locals while it is converted; only a call says their types.
        String desc = insn instanceof MethodInsnNode call ? call.desc : insn instanceof InvokeDynamicInsnNode indy ? indy.desc : null;
        if (desc == null) return false;
        Type[] args = Type.getArgumentTypes(desc);
        if (conversion.depth > args.length) return false;
        InsnList spill = new InsnList();
        InsnList reload = new InsnList();
        int slot = method.maxLocals;
        int[] slots = new int[args.length];
        for (int k = args.length - conversion.depth; k < args.length; k++) {
            slots[k] = slot;
            slot += args[k].getSize();
        }
        for (int k = args.length - 1; k >= args.length - conversion.depth; k--) {
            spill.add(new VarInsnNode(args[k].getOpcode(Opcodes.ISTORE), slots[k]));
        }
        for (int k = args.length - conversion.depth; k < args.length; k++) {
            reload.add(new VarInsnNode(args[k].getOpcode(Opcodes.ILOAD), slots[k]));
        }
        method.maxLocals = slot;
        method.instructions.insertBefore(insn, spill);
        method.instructions.insertBefore(insn, conversion.handOn.call());
        method.instructions.insertBefore(insn, reload);
        return true;
    }

    private static void logSkipped(ClassNode owner, MethodNode method, String what) {
        LOGGER.debug("[Retromod] {}.{} hands on {}; it stays as it was there.", owner.name, method.name, what);
    }

    /** The stack slots an instruction reads as objects, by depth from the top, with the class it wants in each; Object for any. */
    static Map<Integer, String> wantedTypes(AbstractInsnNode insn, MethodNode method) {
        Map<Integer, String> wanted = new HashMap<>();
        int opcode = insn.getOpcode();
        if (insn instanceof MethodInsnNode call) {
            Type[] args = Type.getArgumentTypes(call.desc);
            for (int k = 0; k < args.length; k++) putObject(wanted, args.length - 1 - k, args[k]);
            if (opcode != Opcodes.INVOKESTATIC && !call.name.equals("<init>")) wanted.put(args.length, call.owner);
        } else if (insn instanceof InvokeDynamicInsnNode indy) {
            Type[] args = Type.getArgumentTypes(indy.desc);
            for (int k = 0; k < args.length; k++) putObject(wanted, args.length - 1 - k, args[k]);
        } else if (insn instanceof FieldInsnNode field) {
            if (opcode == Opcodes.PUTFIELD || opcode == Opcodes.PUTSTATIC) putObject(wanted, 0, Type.getType(field.desc));
            if (opcode == Opcodes.PUTFIELD) wanted.put(1, field.owner);
            if (opcode == Opcodes.GETFIELD) wanted.put(0, field.owner);
        } else if (insn instanceof TypeInsnNode type && opcode == Opcodes.CHECKCAST) {
            wanted.put(0, type.desc);
        } else if (opcode == Opcodes.ARETURN) {
            putObject(wanted, 0, Type.getReturnType(method.desc));
        } else if (opcode == Opcodes.AASTORE) {
            // An array element of unknown type is handed on like any object.
            wanted.put(0, "java/lang/Object");
        }
        return wanted;
    }

    private static void putObject(Map<Integer, String> wanted, int depth, Type type) {
        if (type.getSort() == Type.OBJECT) wanted.put(depth, type.getInternalName());
    }

    private static AbstractInsnNode find(Map<AbstractInsnNode, AbstractInsnNode> parents, AbstractInsnNode insn) {
        AbstractInsnNode parent = parents.get(insn);
        if (parent == null || parent == insn) return insn;
        AbstractInsnNode root = find(parents, parent);
        parents.put(insn, root);
        return root;
    }

    private static void union(Map<AbstractInsnNode, AbstractInsnNode> parents, AbstractInsnNode a, AbstractInsnNode b) {
        AbstractInsnNode rootA = find(parents, a), rootB = find(parents, b);
        if (rootA != rootB) parents.put(rootB, rootA);
    }

    /** A value in a frame: its size, its declared class when known, which factory calls may have made it, and whether anything else may have. */
    static final class Origin implements Value {
        static final Origin UNKNOWN = new Origin(1, Set.of(), true, null);
        static final Origin WIDE = new Origin(2, Set.of(), true, null);

        final int size;
        final Set<AbstractInsnNode> producers;
        final boolean other;
        final String type;

        Origin(int size, Set<AbstractInsnNode> producers, boolean other, String type) {
            this.size = size;
            this.producers = producers;
            this.other = other;
            this.type = type;
        }

        static Origin of(int size) {
            return size == 2 ? WIDE : UNKNOWN;
        }

        /** A value of a declared type, such as a parameter, a field or a call's result. */
        static Origin typed(Type type) {
            if (type.getSort() == Type.OBJECT) return new Origin(1, Set.of(), true, type.getInternalName());
            return of(type.getSize());
        }

        @Override public int getSize() { return size; }

        @Override public boolean equals(Object o) {
            return o instanceof Origin that && size == that.size && other == that.other && producers.equals(that.producers)
                    && Objects.equals(type, that.type);
        }

        @Override public int hashCode() { return size * 31 + producers.hashCode() + (other ? 1 : 0) + Objects.hashCode(type); }
    }

    /** Follows factory results through locals and stack copies, and the declared class of every other object value. */
    static final class OriginInterpreter extends Interpreter<Origin> {
        OriginInterpreter() {
            super(Opcodes.ASM9);
        }

        @Override public Origin newValue(Type type) {
            if (type == Type.VOID_TYPE) return null;
            return type == null ? Origin.UNKNOWN : Origin.typed(type);
        }

        @Override public Origin newOperation(AbstractInsnNode insn) {
            return switch (insn.getOpcode()) {
                case Opcodes.LCONST_0, Opcodes.LCONST_1, Opcodes.DCONST_0, Opcodes.DCONST_1 -> Origin.WIDE;
                case Opcodes.LDC -> Origin.of(((LdcInsnNode) insn).cst instanceof Long || ((LdcInsnNode) insn).cst instanceof Double ? 2 : 1);
                case Opcodes.GETSTATIC -> Origin.typed(Type.getType(((FieldInsnNode) insn).desc));
                case Opcodes.NEW -> Origin.typed(Type.getObjectType(((TypeInsnNode) insn).desc));
                default -> Origin.UNKNOWN;
            };
        }

        @Override public Origin copyOperation(AbstractInsnNode insn, Origin value) {
            return value;
        }

        @Override public Origin unaryOperation(AbstractInsnNode insn, Origin value) {
            return switch (insn.getOpcode()) {
                case Opcodes.LNEG, Opcodes.DNEG, Opcodes.I2L, Opcodes.I2D, Opcodes.L2D, Opcodes.F2L, Opcodes.F2D, Opcodes.D2L -> Origin.WIDE;
                case Opcodes.GETFIELD -> Origin.typed(Type.getType(((FieldInsnNode) insn).desc));
                case Opcodes.CHECKCAST -> Origin.typed(Type.getObjectType(((TypeInsnNode) insn).desc));
                default -> Origin.UNKNOWN;
            };
        }

        @Override public Origin binaryOperation(AbstractInsnNode insn, Origin value1, Origin value2) {
            return switch (insn.getOpcode()) {
                case Opcodes.LALOAD, Opcodes.DALOAD, Opcodes.LADD, Opcodes.DADD, Opcodes.LSUB, Opcodes.DSUB, Opcodes.LMUL, Opcodes.DMUL,
                        Opcodes.LDIV, Opcodes.DDIV, Opcodes.LREM, Opcodes.DREM, Opcodes.LSHL, Opcodes.LSHR, Opcodes.LUSHR,
                        Opcodes.LAND, Opcodes.LOR, Opcodes.LXOR -> Origin.WIDE;
                default -> Origin.UNKNOWN;
            };
        }

        @Override public Origin ternaryOperation(AbstractInsnNode insn, Origin value1, Origin value2, Origin value3) {
            return Origin.UNKNOWN;
        }

        @Override public Origin naryOperation(AbstractInsnNode insn, List<? extends Origin> values) {
            if (oldClass(insn) != null) return new Origin(1, Set.of(insn), false, ARGUMENT_TYPE);
            if (insn instanceof MethodInsnNode call) return returned(Type.getReturnType(call.desc));
            if (insn instanceof InvokeDynamicInsnNode indy) return returned(Type.getReturnType(indy.desc));
            return Origin.UNKNOWN;
        }

        private static Origin returned(Type type) {
            return type == Type.VOID_TYPE ? Origin.UNKNOWN : Origin.typed(type);
        }

        @Override public void returnOperation(AbstractInsnNode insn, Origin value, Origin expected) {}

        @Override public Origin merge(Origin a, Origin b) {
            if (a.equals(b)) return a;
            if (a.size != b.size) return Origin.UNKNOWN;
            Set<AbstractInsnNode> producers = Collections.newSetFromMap(new IdentityHashMap<>());
            producers.addAll(a.producers);
            producers.addAll(b.producers);
            String type = Objects.equals(a.type, b.type) ? a.type : null;
            Origin merged = new Origin(a.size, Set.copyOf(producers), a.other || b.other, type);
            return merged.equals(a) ? a : merged;
        }
    }
}
