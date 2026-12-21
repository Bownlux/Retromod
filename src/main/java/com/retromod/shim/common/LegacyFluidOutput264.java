/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.nio.charset.StandardCharsets;

/** Keeps 26.3-shaped fluid outputs working on 26.4, whose output takes baked quads where 26.3's handed out a consumer per layer. */
final class LegacyFluidOutput264 {

    static final String OUTPUT = "net/minecraft/client/renderer/block/FluidRenderer$Output";
    static final String HELPER = RebuiltApiClasses.ROOT + "minecraft/client/renderer/block/LegacyFluidOutputs";
    static final String GET_BUILDER = "(Lnet/minecraft/client/renderer/chunk/ChunkSectionLayer;)Lcom/mojang/blaze3d/vertex/VertexConsumer;";
    static final String FUNCTION = "java/util/function/Function";
    static final String APPLY = "(Ljava/lang/Object;)Ljava/lang/Object;";
    static final String WRAP_DESC = "(L" + FUNCTION + ";)L" + OUTPUT + ";";
    static final String FLAG = "fluid-output-264";
    private static final String METAFACTORY_OWNER = "java/lang/invoke/LambdaMetafactory";

    private LegacyFluidOutput264() {}

    static void register(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, HELPER);
        // A call asks the output for a consumer, which now collects whole quads for the output's put.
        t.registerMethodRedirect(OUTPUT, "getBuilder", GET_BUILDER, HELPER, "getBuilder", "(L" + OUTPUT + ";" + GET_BUILDER.substring(1),
                true);
        // A lambda that answered getBuilder is built as a function of the layer and wrapped in an output that has put.
        t.registerLambdaAdapter(OUTPUT, "getBuilder", GET_BUILDER,
                new RetromodTransformer.LambdaAdapter(FUNCTION, "apply", APPLY, HELPER, "wrap", WRAP_DESC));
        // Lambda adapters do not reach Retromod's own rebuilt classes, so its fluid renderer for old handlers takes the same rewrite here.
        t.registerHostCodeAdapter(FLAG, LegacyFluidOutput264::apply);
    }

    /** Rewrites each lambda that implements the old output into a function wrapped by the helper; other bytes come back unchanged. */
    static byte[] apply(byte[] bytes) {
        if (bytes == null || !new String(bytes, StandardCharsets.ISO_8859_1).contains(OUTPUT)) return bytes;
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        boolean changed = false;
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (insn instanceof InvokeDynamicInsnNode indy && isOldOutputLambda(indy)) {
                    // The function takes the same captures and the same body; only the interface it is built as changes.
                    Type[] captures = Type.getArgumentTypes(indy.desc);
                    InvokeDynamicInsnNode function = new InvokeDynamicInsnNode("apply",
                            Type.getMethodDescriptor(Type.getObjectType(FUNCTION), captures), indy.bsm,
                            Type.getMethodType(APPLY), indy.bsmArgs[1], indy.bsmArgs[2]);
                    method.instructions.insert(indy, new MethodInsnNode(Opcodes.INVOKESTATIC, HELPER, "wrap", WRAP_DESC, false));
                    method.instructions.set(indy, function);
                    changed = true;
                }
            }
        }
        if (!changed) return bytes;
        // The function takes the output's stack slot until the wrap turns it back into an output, so frames and sizes hold.
        ClassWriter writer = new ClassWriter(0);
        node.accept(writer);
        return writer.toByteArray();
    }

    // A plain metafactory lambda named getBuilder that makes the old output, taking a layer and answering a consumer.
    private static boolean isOldOutputLambda(InvokeDynamicInsnNode indy) {
        if (!"getBuilder".equals(indy.name) || !Type.getReturnType(indy.desc).getInternalName().equals(OUTPUT)) return false;
        Handle bootstrap = indy.bsm;
        if (!METAFACTORY_OWNER.equals(bootstrap.getOwner()) || !"metafactory".equals(bootstrap.getName())) return false;
        return indy.bsmArgs.length == 3 && indy.bsmArgs[0] instanceof Type sam && GET_BUILDER.equals(sam.getDescriptor());
    }
}
