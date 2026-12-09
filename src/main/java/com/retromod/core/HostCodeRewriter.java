/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import com.retromod.util.SafeClassWriter;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.function.Function;
import java.util.function.Predicate;

/** Applies a newer host's redirects to one of Retromod's own synthetic or rebuilt classes before it is embedded. */
final class HostCodeRewriter {

    private static final Logger LOGGER = LoggerFactory.getLogger("retromod-host-code");

    /** The redirect and bridge lookups the transformer registered for host code. */
    record Tables(Function<RetromodTransformer.MethodKey, RetromodTransformer.MethodTarget> methods,
                  Predicate<RetromodTransformer.MethodKey> uncast,
                  Function<RetromodTransformer.FieldKey, RetromodTransformer.FieldStaticBridge> staticFields,
                  Predicate<String> interfaceOwner) {}

    private HostCodeRewriter() {}

    /** Returns the original bytes when nothing matches or the rewrite fails. */
    static byte[] apply(byte[] classBytes, Tables tables) {
        try {
            ClassReader reader = new ClassReader(classBytes);
            ClassNode node = new ClassNode();
            reader.accept(node, 0);
            Rewrites rewrites = new Rewrites();
            for (MethodNode method : node.methods) {
                if (method.instructions == null) continue;
                for (AbstractInsnNode insn : method.instructions.toArray()) {
                    if (insn instanceof MethodInsnNode call) {
                        rewriteCall(node.name, method, call, tables, rewrites);
                    } else if (insn instanceof FieldInsnNode field && field.getOpcode() == Opcodes.GETSTATIC) {
                        rewriteStaticRead(node.name, method, field, tables, rewrites);
                    }
                }
            }
            if (rewrites.count == 0) return classBytes;
            // A result left uncast changes a stack type, so the frames are computed again.
            ClassWriter writer = rewrites.retyped
                    ? new SafeClassWriter(reader, ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS)
                    : new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
            node.accept(writer);
            LOGGER.debug("Applied {} host redirect(s) to {}", rewrites.count, node.name);
            return writer.toByteArray();
        } catch (Throwable t) {
            LOGGER.debug("Host redirects skipped for a Retromod class ({}); left unchanged", t.toString());
            return classBytes;
        }
    }

    private static final class Rewrites {
        int count;
        boolean retyped;
    }

    private static void rewriteCall(String self, MethodNode method, MethodInsnNode call, Tables tables,
            Rewrites rewrites) {
        RetromodTransformer.MethodKey key = new RetromodTransformer.MethodKey(call.owner, call.name, call.desc);
        RetromodTransformer.MethodTarget target = tables.methods().apply(key);
        // A redirect's own helper keeps its calls, or it would call itself.
        if (target == null || target.owner().equals(self)) return;
        int opcode = call.getOpcode();
        boolean instance = opcode != Opcodes.INVOKESTATIC;
        boolean constructor = "<init>".equals(call.name);
        // A super call or constructor only changes its descriptor; anything more would need the transformer's adapters.
        if (opcode == Opcodes.INVOKESPECIAL
                && (!target.owner().equals(call.owner) || !target.name().equals(call.name) || target.devirtualize())) {
            return;
        }
        if (constructor && !"<init>".equals(target.name())) return;
        String oldReturn = Type.getReturnType(call.desc).getDescriptor();
        String newReturn = Type.getReturnType(target.desc()).getDescriptor();
        // A primitive result may only change within the int-sized types the stack treats alike.
        if (!oldReturn.equals(newReturn) && (isPrimitive(oldReturn) || isPrimitive(newReturn))
                && !("ZBCSI".contains(oldReturn) && "ZBCSI".contains(newReturn))) {
            return;
        }
        boolean receiverAsArgument = instance && opcode != Opcodes.INVOKESPECIAL && (target.devirtualize()
                || Type.getArgumentTypes(target.desc()).length == Type.getArgumentTypes(call.desc).length + 1);
        if (receiverAsArgument) {
            call.setOpcode(Opcodes.INVOKESTATIC);
            call.itf = tables.interfaceOwner().test(target.owner());
        } else if (!target.owner().equals(call.owner)) {
            // An instance call keeps its receiver only on its own owner.
            if (instance) return;
            call.itf = tables.interfaceOwner().test(target.owner());
        }
        call.owner = target.owner();
        call.name = target.name();
        call.desc = target.desc();
        rewrites.count++;
        if (oldReturn.equals(newReturn) || !(oldReturn.startsWith("L") || oldReturn.startsWith("["))) return;
        if (tables.uncast().test(key)) {
            rewrites.retyped = true;
            return;
        }
        // The old code expects the old return class, as the transformer gives a mod.
        method.instructions.insert(call, new TypeInsnNode(Opcodes.CHECKCAST, Type.getType(oldReturn).getInternalName()));
    }

    private static boolean isPrimitive(String descriptor) {
        return descriptor.length() == 1;
    }

    private static void rewriteStaticRead(String self, MethodNode method, FieldInsnNode read, Tables tables,
            Rewrites rewrites) {
        RetromodTransformer.FieldStaticBridge bridge = tables.staticFields().apply(
                new RetromodTransformer.FieldKey(read.owner, read.name));
        if (bridge == null || bridge.owner().equals(self)) return;
        Type field = Type.getType(read.desc);
        Type returned = Type.getReturnType(bridge.getterDesc());
        // Only an object field read through a getter of an object type is rewritten; boxing stays with the transformer.
        if (field.getSort() < Type.ARRAY || returned.getSort() < Type.ARRAY) return;
        MethodInsnNode getter = new MethodInsnNode(Opcodes.INVOKESTATIC, bridge.owner(), bridge.getterName(),
                bridge.getterDesc(), tables.interfaceOwner().test(bridge.owner()));
        method.instructions.set(read, getter);
        if (!field.equals(returned)) {
            method.instructions.insert(getter, new TypeInsnNode(Opcodes.CHECKCAST, field.getInternalName()));
        }
        rewrites.count++;
    }
}
