/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.BasicVerifier;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

/** Old overrides of the hooks NeoForge 26.4.0.34 renamed get the forms those builds call, and old calls take them too. */
class LegacyNeoForgeBeta34OverridesTest {

    private static final String BLOCK = LegacyNeoForgeBeta34Overrides.BLOCK;
    private static final String CHEST = "net/minecraft/world/level/block/ChestBlock";
    private static final String FIRE = LegacyNeoForgeBeta34.BLOCK_FIRE;
    private static final String NEIGHBOR = LegacyNeoForgeBeta34Overrides.OLD_NEIGHBOR;
    private static final String ANALOG = LegacyNeoForgeBeta34Overrides.ANALOG;
    private static final Set<String> ALL = Set.copyOf(LegacyNeoForgeBeta34Overrides.FLAGS);

    // The mod's classes and what they extend, as the hierarchy proof would find them.
    private static final Map<String, String> PARENTS = Map.of("mod/StorageBlock", CHEST, "mod/Leaves", BLOCK, "mod/HandItems",
            LegacyNeoForgeBeta34.ITEM_EXTENSIONS, "mod/Tint", LegacyNeoForgeBeta34.FLUID_TINT, "mod/Computer", LegacyNeoForgeBeta34.ITEM,
            "mod/Badge", LegacyNeoForgeBeta34.DECORATOR, CHEST, BLOCK, "mod/Barrel", "mod/StorageBlock",
            "mod/Rail", LegacyNeoForgeBeta34.BASE_RAIL);
    private static final BiPredicate<String, String> INHERITS = (child, ancestor) -> {
        for (String current = child; current != null; current = PARENTS.get(current)) if (current.equals(ancestor)) return true;
        return false;
    };

    @Test
    @DisplayName("A storage block's onNeighborChange runs for a neighbor's signal change, and its super call to the chest is dropped")
    void neighborChangeReachesTheOldHook() throws AnalyzerException {
        ClassNode out = apply(storageBlock(), ALL, name -> null);

        MethodNode bridge = method(out, "handlesAnalogSignal", ANALOG);
        assertNotNull(bridge, "26.4.0.34 asks handlesAnalogSignal where 26.4.0.0 called onNeighborChange");
        assertTrue(calls(bridge).contains("INVOKEVIRTUAL mod/StorageBlock.onNeighborChange" + NEIGHBOR),
                "called as the state called it, so a subclass's override runs: " + calls(bridge));
        assertTrue(calls(bridge).contains("INVOKESPECIAL " + CHEST + ".handlesAnalogSignal" + ANALOG), "the host's answer follows");
        assertFalse(calls(method(out, "onNeighborChange", NEIGHBOR)).stream().anyMatch(call -> call.contains("onNeighborChange")),
                "the chest's onNeighborChange was NeoForge's empty default, which 26.4.0.34 removed");
        verify(out);
    }

    @Test
    @DisplayName("The old hook gets this block's position and the changed block's, as 26.4.0.0's Level passed them")
    void neighborChangeGetsTheRightPositions() {
        // 26.4.0.34's Level asks a neighbor's state handlesAnalogSignal(level, changedPos, direction.getOpposite(), false),
        // where the neighbor sits at changedPos.relative(direction); 26.4.0.0 called onNeighborChange(level, neighborPos, changedPos).
        MethodNode bridge = method(apply(storageBlock(), ALL, name -> null), "handlesAnalogSignal", ANALOG);
        List<String> hook = argumentsOf(bridge, "onNeighborChange", "this", "state", "level", "signalPos", "side", "indirect");
        assertEquals(List.of("this", "state", "level", "signalPos.relative(side.getOpposite())", "signalPos"), hook);

        // A host call of block.onNeighborChange(state, level, pos, neighbor) asks the block the way 26.4.0.34's Level does.
        MethodNode helper = method(helperClass(), "neighborChanged", null);
        List<String> ask = argumentsOf(helper, "handlesAnalogSignal", "block", "state", "level", "pos", "neighbor");
        assertEquals(List.of("block", "state", "level", "neighbor",
                "Direction.getNearest(neighbor.getX() - pos.getX(), neighbor.getY() - pos.getY(), neighbor.getZ() - pos.getZ(), null)",
                "false"), ask);
    }

    @Test
    @DisplayName("A block's flammability overrides answer the burn and ignite odds")
    void fireOddsReachTheOldOverrides() throws AnalyzerException {
        ClassNode out = apply(leaves(), ALL, name -> null);

        assertTrue(calls(method(out, "getBurnOdds", FIRE)).contains("INVOKESPECIAL mod/Leaves.getFlammability" + FIRE));
        assertTrue(calls(method(out, "getIgniteOdds", FIRE)).contains("INVOKESPECIAL mod/Leaves.getFireSpreadSpeed" + FIRE));
        verify(out);
    }

    @Test
    @DisplayName("The hand transform, fluid tint, creator mod id, item decorator and rail shape overrides get their new forms")
    void clientAndItemHooks() throws AnalyzerException {
        ClassNode hands = apply(override("mod/HandItems", LegacyNeoForgeBeta34.ITEM_EXTENSIONS, true, "applyForgeHandTransform",
                LegacyNeoForgeBeta34.HAND_TRANSFORM), ALL, name -> null);
        assertNotNull(method(hands, "applyCustomHandTransform", LegacyNeoForgeBeta34.HAND_TRANSFORM));
        verify(hands);

        ClassNode tint = apply(override("mod/Tint", LegacyNeoForgeBeta34.FLUID_TINT, true, "colorAsStack", LegacyNeoForgeBeta34.OLD_TINT),
                ALL, name -> null);
        MethodNode tintBridge = method(tint, "colorAsStack", LegacyNeoForgeBeta34.NEW_TINT);
        assertTrue(calls(tintBridge).contains("INVOKESPECIAL mod/Tint.colorAsStack" + LegacyNeoForgeBeta34.OLD_TINT));
        verify(tint);

        ClassNode computer = apply(override("mod/Computer", LegacyNeoForgeBeta34.ITEM, false, "getCreatorModId",
                LegacyNeoForgeBeta34.OLD_CREATOR), ALL, name -> null);
        assertTrue(calls(method(computer, "getCreatorModId", LegacyNeoForgeBeta34.NEW_CREATOR))
                .contains("INVOKESPECIAL mod/Computer.getCreatorModId" + LegacyNeoForgeBeta34.OLD_CREATOR));
        assertTrue(calls(method(computer, "getCreatorModId", LegacyNeoForgeBeta34.OLD_CREATOR))
                .contains("INVOKESPECIAL " + LegacyNeoForgeBeta34.ITEM + ".getCreatorModId" + LegacyNeoForgeBeta34.NEW_CREATOR),
                "the old override's super call keeps its kind and loses the registries");
        verify(computer);

        ClassNode badge = apply(override("mod/Badge", LegacyNeoForgeBeta34.DECORATOR, true, "render", LegacyNeoForgeBeta34Overrides.DECORATE_OLD),
                ALL, name -> null);
        assertNotNull(method(badge, "extractMainDecorations", LegacyNeoForgeBeta34Overrides.DECORATE_NEW));
        verify(badge);

        ClassNode rail = apply(override("mod/Rail", LegacyNeoForgeBeta34.BASE_RAIL, false, "getRailDirection", LegacyNeoForgeBeta34.RAIL_SHAPE),
                ALL, name -> null);
        assertTrue(calls(method(rail, "getRailShape", LegacyNeoForgeBeta34.RAIL_SHAPE))
                .contains("INVOKESPECIAL mod/Rail.getRailDirection" + LegacyNeoForgeBeta34.RAIL_SHAPE), "a custom rail still decides its shape");
        verify(rail);
    }

    @Test
    @DisplayName("Without the flags, as on NeoForge 26.4.0.0, nothing changes")
    void nothingWithoutFlags() {
        byte[] block = storageBlock();
        assertSame(block, LegacyNeoForgeBeta34Overrides.apply(block, flag -> false, INHERITS, name -> null));
    }

    @Test
    @DisplayName("A subclass's super call to a jar class that declares onNeighborChange is kept, and the subclass gets no second bridge")
    void ownHookCallsStay() {
        byte[] parent = storageBlock();
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "mod/Barrel", null, "mod/StorageBlock", null);
        neighborOverride(cw, "mod/StorageBlock");
        cw.visitEnd();
        ClassNode out = apply(cw.toByteArray(), ALL, name -> name.equals("mod/StorageBlock") ? parent : null);

        assertTrue(calls(method(out, "onNeighborChange", NEIGHBOR)).contains("INVOKESPECIAL mod/StorageBlock.onNeighborChange" + NEIGHBOR));
        assertNull(method(out, "handlesAnalogSignal", ANALOG), "the storage block's bridge reaches this override, once");
    }

    // A storage block that reacts to a neighbor's change and passes it on to the chest, as Sophisticated Storage's does.
    private static byte[] storageBlock() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "mod/StorageBlock", null, CHEST, null);
        neighborOverride(cw, CHEST);
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void neighborOverride(ClassWriter cw, String superName) {
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "onNeighborChange", NEIGHBOR, null, null);
        mv.visitCode();
        for (int slot = 0; slot <= 4; slot++) mv.visitVarInsn(Opcodes.ALOAD, slot);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, superName, "onNeighborChange", NEIGHBOR, false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static byte[] leaves() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "mod/Leaves", null, BLOCK, null);
        for (String name : List.of("getFlammability", "getFireSpreadSpeed")) {
            MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, name, FIRE, null, null);
            mv.visitCode();
            mv.visitIntInsn(Opcodes.BIPUSH, 60);
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    // One override of the old method; a class override of getCreatorModId calls super as cc-tweaked's might.
    private static byte[] override(String name, String parent, boolean itf, String method, String desc) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, itf ? "java/lang/Object" : parent, itf ? new String[] {parent} : null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, method, desc, null, null);
        mv.visitCode();
        if (method.equals("getCreatorModId")) {
            for (int slot = 0; slot <= 2; slot++) mv.visitVarInsn(Opcodes.ALOAD, slot);
            mv.visitMethodInsn(Opcodes.INVOKESPECIAL, parent, method, desc, false);
            mv.visitInsn(Opcodes.ARETURN);
        } else {
            org.objectweb.asm.Type result = org.objectweb.asm.Type.getReturnType(desc);
            mv.visitInsn(result.getSort() == org.objectweb.asm.Type.OBJECT ? Opcodes.ACONST_NULL : Opcodes.ICONST_0);
            mv.visitInsn(result.getOpcode(Opcodes.IRETURN));
        }
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static ClassNode apply(byte[] bytes, Set<String> flags, Function<String, byte[]> jar) {
        byte[] out = LegacyNeoForgeBeta34Overrides.apply(bytes, flags::contains, INHERITS, jar);
        ClassNode node = new ClassNode();
        new ClassReader(out).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name, String desc) {
        return node.methods.stream().filter(m -> m.name.equals(name) && (desc == null || m.desc.equals(desc))).findFirst().orElse(null);
    }

    private static ClassNode helperClass() {
        ClassNode node = new ClassNode();
        new ClassReader(LegacyNeoForgeBeta34.generateHelper()).accept(node, 0);
        return node;
    }

    /** The arguments of the first call to {@code target}, as expressions over the parameters {@code names} (by slot). */
    private static List<String> argumentsOf(MethodNode method, String target, String... names) {
        // Straight-line reading: a branch is taken as falling through.
        java.util.Map<Integer, String> locals = new java.util.HashMap<>();
        for (int slot = 0; slot < names.length; slot++) locals.put(slot, names[slot]);
        java.util.Deque<String> stack = new java.util.ArrayDeque<>();
        for (AbstractInsnNode insn : method.instructions) {
            switch (insn.getOpcode()) {
                case Opcodes.ALOAD, Opcodes.ILOAD -> stack.push(locals.get(((org.objectweb.asm.tree.VarInsnNode) insn).var));
                case Opcodes.ASTORE -> locals.put(((org.objectweb.asm.tree.VarInsnNode) insn).var, stack.pop());
                case Opcodes.ACONST_NULL -> stack.push("null");
                case Opcodes.ICONST_0 -> stack.push("false");
                case Opcodes.ISUB -> {
                    String right = stack.pop();
                    stack.push(stack.pop() + " - " + right);
                }
                case Opcodes.IFNE, Opcodes.IFEQ, Opcodes.IFNULL, Opcodes.POP -> stack.pop();
                case Opcodes.INVOKEVIRTUAL, Opcodes.INVOKESPECIAL, Opcodes.INVOKESTATIC, Opcodes.INVOKEINTERFACE -> {
                    MethodInsnNode call = (MethodInsnNode) insn;
                    int count = org.objectweb.asm.Type.getArgumentTypes(call.desc).length;
                    List<String> args = new java.util.ArrayList<>();
                    for (int i = 0; i < count; i++) args.add(0, stack.pop());
                    boolean isStatic = call.getOpcode() == Opcodes.INVOKESTATIC;
                    String receiver = isStatic ? call.owner.substring(call.owner.lastIndexOf('/') + 1) : stack.pop();
                    if (call.name.equals(target)) {
                        if (!isStatic) args.add(0, receiver);
                        return args;
                    }
                    if (org.objectweb.asm.Type.getReturnType(call.desc).getSort() != org.objectweb.asm.Type.VOID) {
                        stack.push(receiver + "." + call.name + "(" + String.join(", ", args) + ")");
                    }
                }
                default -> {
                    if (insn.getOpcode() >= 0) fail("unexpected instruction " + insn.getOpcode() + " before " + target);
                }
            }
        }
        return fail(target + " is never called in " + method.name);
    }

    private static List<String> calls(MethodNode method) {
        List<String> calls = new java.util.ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call) {
                String kind = switch (call.getOpcode()) {
                    case Opcodes.INVOKESPECIAL -> "INVOKESPECIAL";
                    case Opcodes.INVOKESTATIC -> "INVOKESTATIC";
                    case Opcodes.INVOKEINTERFACE -> "INVOKEINTERFACE";
                    default -> "INVOKEVIRTUAL";
                };
                calls.add(kind + " " + call.owner + "." + call.name + call.desc);
            }
        }
        return calls;
    }

    // Every method keeps a consistent stack: the bridges carry their own frames and the rewrites stay straight-line.
    private static void verify(ClassNode node) throws AnalyzerException {
        for (MethodNode method : node.methods) new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
    }
}
