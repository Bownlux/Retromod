/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.util.SafeClassWriter;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.Frame;
import org.objectweb.asm.tree.analysis.SourceInterpreter;
import org.objectweb.asm.tree.analysis.SourceValue;
import org.objectweb.asm.Handle;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Calls an inherited method on a boat through AbstractBoat, since 1.21.2 chest boats stopped being Boats.
 * Old code that keeps a chest boat or a boat in one Boat variable otherwise fails verification.
 */
public final class LegacyBoatReceiverAdapter {

    public static final String FLAG = "legacy-boat-receiver";

    // Boat's 1.21.2 to 1.21.11 name and its 26.x name, where both hold Mojang names.
    private static final List<String> BOAT_NAMES = List.of("net/minecraft/world/entity/vehicle/boat/Boat",
            "net/minecraft/world/entity/vehicle/Boat");
    private static final byte[] MARKER = "/Boat".getBytes(StandardCharsets.ISO_8859_1);

    // Whether a public method is inherited by Boat from AbstractBoat or above, keyed by "name desc".
    private static final Map<String, Boolean> INHERITED = new ConcurrentHashMap<>();

    private LegacyBoatReceiverAdapter() {}

    /** Turns the adapter on when the host's Boat extends an AbstractBoat that chest boats share. */
    public static void register(RetromodTransformer t) {
        if (hostBoat() != null) t.enablePostProcess(FLAG);
    }

    /** The host's Boat class when it has the 1.21.2 shape, or null. */
    static ClassNode hostBoat() {
        for (String name : BOAT_NAMES) {
            ClassNode boat = ClassResourceInspector.read(name);
            if (boat != null && boat.superName != null && boat.superName.endsWith("/AbstractBoat")) return boat;
        }
        return null;
    }

    public static byte[] apply(byte[] classBytes) {
        if (classBytes == null || !StaticFieldIdStamper.containsBytes(classBytes, MARKER)) return classBytes;
        ClassNode boat = hostBoat();
        if (boat == null) return classBytes;
        ClassNode node = new ClassNode();
        new ClassReader(classBytes).accept(node, 0);
        Map<String, String> retyped = retypeMixedBoatReturns(node, boat);
        int changed = retyped.size();
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (!(insn instanceof MethodInsnNode call)) continue;
                // A call to a method retyped above names its new descriptor.
                String newDesc = call.owner.equals(node.name) ? retyped.get(call.name + call.desc) : null;
                if (newDesc != null) {
                    call.desc = newDesc;
                    continue;
                }
                if (call.getOpcode() != Opcodes.INVOKEVIRTUAL
                        || !call.owner.equals(boat.name) || !inheritedPublic(boat, call.name, call.desc)) {
                    continue;
                }
                // Same method, resolved from a type every boat shares, so a chest boat in the variable still verifies.
                call.owner = boat.superName;
                changed++;
            }
        }
        if (changed == 0) return classBytes;
        // Only owners changed, so the class keeps its stack map frames; a retyped return needs them again.
        ClassWriter writer = retyped.isEmpty() ? new ClassWriter(0) : new SafeClassWriter(ClassWriter.COMPUTE_FRAMES);
        node.accept(writer);
        return writer.toByteArray();
    }

    /** Retypes a private method that hands back a chest boat as a Boat to return AbstractBoat; old name and desc to new desc. */
    static Map<String, String> retypeMixedBoatReturns(ClassNode node, ClassNode boat) {
        // Chest boats and rafts stopped being Boats in 1.21.2, and AbstractBoat is what every boat shares.
        String oldReturn = ")L" + boat.name + ";";
        Map<String, String> retyped = new HashMap<>();
        for (MethodNode method : node.methods) {
            if ((method.access & Opcodes.ACC_PRIVATE) == 0 || !method.desc.endsWith(oldReturn)) continue;
            // Only a method that returns such a boat failed to verify; one that only spawns one keeps its type.
            if (!returnsOtherBoat(node.name, method, boat)) continue;
            // A method reference or a nestmate's direct call would keep the old descriptor, so such a method is left as it was.
            if (namedOutsideCalls(node, method) || nestmateCalls(node, method)) continue;
            String newDesc = method.desc.substring(0, method.desc.length() - oldReturn.length()) + ")L" + boat.superName + ";";
            retyped.put(method.name + method.desc, newDesc);
            method.desc = newDesc;
            method.signature = null;
        }
        return retyped;
    }

    /** Whether a value returned by the method can be a chest boat or raft: built there, cast to one, or returned by a call. */
    static boolean returnsOtherBoat(String owner, MethodNode method, ClassNode boat) {
        Frame<SourceValue>[] frames;
        try {
            frames = new Analyzer<>(new SourceInterpreter()).analyze(owner, method);
        } catch (AnalyzerException unreadable) {
            return false;
        }
        Set<AbstractInsnNode> seen = new HashSet<>();
        AbstractInsnNode[] insns = method.instructions.toArray();
        for (int i = 0; i < frames.length; i++) {
            if (insns[i].getOpcode() != Opcodes.ARETURN || frames[i] == null) continue;
            SourceValue top = frames[i].getStack(frames[i].getStackSize() - 1);
            for (AbstractInsnNode source : top.insns) {
                if (producesOtherBoat(source, method, frames, boat, seen)) return true;
            }
        }
        return false;
    }

    // Follows copies through the stack and locals back to the instruction that made the value.
    private static boolean producesOtherBoat(AbstractInsnNode insn, MethodNode method, Frame<SourceValue>[] frames,
            ClassNode boat, Set<AbstractInsnNode> seen) {
        if (!seen.add(insn)) return false;
        if (insn instanceof TypeInsnNode type) {
            boolean makes = type.getOpcode() == Opcodes.NEW || type.getOpcode() == Opcodes.CHECKCAST;
            return makes && boatButNotBoat(type.desc, boat);
        }
        if (insn instanceof MethodInsnNode call) {
            org.objectweb.asm.Type returned = org.objectweb.asm.Type.getReturnType(call.desc);
            return returned.getSort() == org.objectweb.asm.Type.OBJECT && boatButNotBoat(returned.getInternalName(), boat);
        }
        int index = method.instructions.indexOf(insn);
        Frame<SourceValue> before = frames[index];
        if (before == null) return false;
        java.util.Collection<AbstractInsnNode> sources;
        if (insn instanceof org.objectweb.asm.tree.VarInsnNode load && insn.getOpcode() == Opcodes.ALOAD) {
            sources = before.getLocal(load.var).insns;
        } else if (insn.getOpcode() == Opcodes.ASTORE || insn.getOpcode() == Opcodes.DUP) {
            sources = before.getStack(before.getStackSize() - 1).insns;
        } else {
            return false;
        }
        for (AbstractInsnNode source : sources) {
            if (producesOtherBoat(source, method, frames, boat, seen)) return true;
        }
        return false;
    }

    /** Whether the class names the method in a method handle, as {@code this::getBoat} does. */
    private static boolean namedOutsideCalls(ClassNode node, MethodNode method) {
        for (MethodNode other : node.methods) {
            for (AbstractInsnNode insn : other.instructions) {
                if (insn instanceof InvokeDynamicInsnNode indy) {
                    for (Object arg : indy.bsmArgs) if (handles(arg, node.name, method)) return true;
                    if (handles(indy.bsm, node.name, method)) return true;
                }
                if (insn instanceof LdcInsnNode ldc && handles(ldc.cst, node.name, method)) return true;
            }
        }
        return false;
    }

    private static boolean handles(Object value, String owner, MethodNode method) {
        return value instanceof Handle handle && handle.getOwner().equals(owner)
                && handle.getName().equals(method.name) && handle.getDesc().equals(method.desc);
    }

    /** Whether another class of the nest calls or names the method, or cannot be read to rule it out. */
    private static boolean nestmateCalls(ClassNode node, MethodNode method) {
        Set<String> nest = new HashSet<>();
        if (node.nestMembers != null) nest.addAll(node.nestMembers);
        if (node.nestHostClass != null) {
            nest.add(node.nestHostClass);
            ClassNode host = readJarClass(node.nestHostClass);
            if (host == null) return true;
            if (host.nestMembers != null) nest.addAll(host.nestMembers);
        }
        nest.remove(node.name);
        for (String member : nest) {
            ClassNode other = readJarClass(member);
            if (other == null) return true;
            for (MethodNode code : other.methods) {
                for (AbstractInsnNode insn : code.instructions) {
                    if (insn instanceof MethodInsnNode call && call.owner.equals(node.name)
                            && call.name.equals(method.name) && call.desc.equals(method.desc)) {
                        return true;
                    }
                }
            }
            if (namedOutsideCalls(withName(other, node.name), method)) return true;
        }
        return false;
    }

    // The member's methods, scanned for handles to the owner's method.
    private static ClassNode withName(ClassNode member, String ownerName) {
        ClassNode view = new ClassNode();
        view.name = ownerName;
        view.methods = member.methods;
        return view;
    }

    private static ClassNode readJarClass(String name) {
        byte[] bytes = RetromodTransformer.readCurrentJarClassForAdapter(name);
        if (bytes == null) return null;
        ClassNode read = new ClassNode();
        new ClassReader(bytes).accept(read, ClassReader.SKIP_FRAMES);
        return read;
    }

    /** Whether a class reaches AbstractBoat without passing Boat, as chest boats and rafts do since 1.21.2. */
    static boolean boatButNotBoat(String type, ClassNode boat) {
        String current = type;
        for (int depth = 0; current != null && depth < 16; depth++) {
            if (current.equals(boat.name)) return false;
            if (current.equals(boat.superName)) return true;
            ClassNode shape = current.startsWith("net/minecraft/") ? ClassResourceInspector.read(current)
                    : RetromodTransformer.readCurrentJarClassShapeForAdapter(current);
            if (shape == null) return false;
            current = shape.superName;
        }
        return false;
    }

    /** Whether Boat does not declare the method itself and a public one is found above it. */
    static boolean inheritedPublic(ClassNode boat, String name, String desc) {
        return INHERITED.computeIfAbsent(boat.name + "." + name + desc, key -> {
            if (declares(boat, name, desc) != null) return false;
            String owner = boat.superName;
            for (int depth = 0; owner != null && depth < 8; depth++) {
                ClassNode type = ClassResourceInspector.read(owner);
                if (type == null) return false;
                MethodNode found = declares(type, name, desc);
                if (found != null) return (found.access & Opcodes.ACC_PUBLIC) != 0 && (found.access & Opcodes.ACC_STATIC) == 0;
                owner = type.superName;
            }
            return false;
        });
    }

    private static MethodNode declares(ClassNode type, String name, String desc) {
        for (MethodNode method : type.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) return method;
        }
        return null;
    }
}
