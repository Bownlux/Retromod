/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Calls corpus mods make through a game type to members they also override reach the dispatch guard on 26.4. */
class OwnOverrideRoutes264Test {

    private static final String MC = "net/minecraft/";
    private static final String GUARD = "com/retromod/legacyapi/minecraft/oldshape/OldShapeDispatch";

    /** Each old call: owner, name, descriptor, as fancymenu, BiomesOPlenty, Iceberg and lithostitched make them. */
    private static final String[][] CALLS = {
        {MC + "client/gui/components/AbstractWidget", "isHoveredOrFocused", "()Z"},
        {MC + "world/level/material/Fluid", "isSame", "(L" + MC + "world/level/material/Fluid;)Z"},
        {MC + "world/level/Level", "gatherChunkSourceStats", "()Ljava/lang/String;"},
        {MC + "world/level/Level", "potionBrewing", "()L" + MC + "world/item/alchemy/PotionBrewing;"},
        {MC + "world/level/biome/BiomeSource", "addDebugInfo",
                "(Ljava/util/List;L" + MC + "core/BlockPos;L" + MC + "world/level/biome/Climate$Sampler;)V"},
    };

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void reset() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("each call goes through the guard to its rebuilt member, so a mod's own override of the old member still runs")
    void overriddenMembersAreGuarded() {
        Map<String, byte[]> out = BridgeHarness.transform("26.4.1", t -> {
            LegacyOldGui264.register(t);
            LegacyMembers264.register(t);
            LegacyWorldCommands264.register(t);
            LegacyPotionBrewingApi.registerClasses(t);
        }, Map.of("test/routes/Calls", calls()));

        for (int i = 0; i < CALLS.length; i++) {
            MethodNode method = BridgeHarness.method(out.get("test/routes/Calls"), "call" + i);
            InvokeDynamicInsnNode site = null;
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof InvokeDynamicInsnNode indy) site = indy;
            }
            String call = CALLS[i][0] + "." + CALLS[i][1];
            assertNotNull(site, call + " must link through the guard");
            assertEquals(GUARD, site.bsm.getOwner(), call);
            assertEquals(CALLS[i][1], site.name, "the guard looks the override up by the old name");
            assertTrue(((Handle) site.bsmArgs[0]).getOwner().startsWith("com/retromod/"), call + " still falls back to the rebuilt member");
        }
    }

    /** One static method per call, {@code callN(Owner receiver, args...) { return receiver.name(args...); }}. */
    private static byte[] calls() {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "test/routes/Calls", null, "java/lang/Object", null);
        for (int i = 0; i < CALLS.length; i++) {
            String owner = CALLS[i][0];
            String desc = CALLS[i][2];
            Type returned = Type.getReturnType(desc);
            String methodDesc = "(L" + owner + ";" + desc.substring(1);
            MethodVisitor mv = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "call" + i, methodDesc, null, null);
            mv.visitCode();
            int slot = 0;
            for (Type argument : Type.getArgumentTypes(methodDesc)) {
                mv.visitVarInsn(argument.getOpcode(Opcodes.ILOAD), slot);
                slot += argument.getSize();
            }
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, owner, CALLS[i][1], desc, false);
            mv.visitInsn(returned.getOpcode(Opcodes.IRETURN));
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        writer.visitEnd();
        return writer.toByteArray();
    }
}
