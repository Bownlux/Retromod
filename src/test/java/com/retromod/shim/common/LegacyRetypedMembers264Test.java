/*
 * Retromod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.core.VersionShim;
import com.retromod.mapping.IntermediaryToMojangMapper;
import com.retromod.shim.ShimRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.ServiceLoader;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Old overrides of host methods whose last parameter 26.4 retyped, in mods that live under com/retromod as well. */
class LegacyRetypedMembers264Test {

    private static final String SOUND_SET = "(Lnet/minecraft/world/level/block/sounds/BlockSoundSet;)V";

    @AfterEach
    void reset() {
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    void aFabric1201GallopOverrideInATestModPackageGetsTheSoundSetForm() {
        RetromodTransformer t = fabricChainFrom1201();
        ClassNode zebra = read(t.transformClass(intermediaryZebra("com/retromod/testmod/tests/Zebra"), "com/retromod/testmod/tests/Zebra"));

        assertTrue(zebra.methods.stream().anyMatch(m -> m.name.equals("playGallopSound") && m.desc.equals(SOUND_SET)),
                "26.4's horse calls the sound set form, so the test mod's zebra needs it as much as any other mod's");
        MethodNode old = zebra.methods.stream().filter(m -> m.name.equals("playGallopSound") && !m.desc.equals(SOUND_SET))
                .findFirst().orElseThrow();
        assertTrue(callsWith(old, "net/minecraft/world/entity/animal/equine/Horse", SOUND_SET),
                "the old override's super call reaches 26.4's sound set form");
    }

    @Test
    void retromodsOwnRebuiltClassesAreLeftAlone() {
        RetromodTransformer t = fabricChainFrom1201();
        byte[] own = t.transformClass(intermediaryZebra("com/retromod/legacyapi/probe/Zebra"), "com/retromod/legacyapi/probe/Zebra");

        assertArrayEquals(own, LegacyRetypedMembers264.apply(own, flag -> true), "a rebuilt class is compiled for the new form already");
    }

    // The chain a 1.20.1 Fabric mod takes to 26.4, as the CLI and the game register it.
    private static RetromodTransformer fabricChainFrom1201() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        RetromodTransformer t = RetromodTransformer.getInstance();
        t.clearRedirectsForTesting();
        IntermediaryToMojangMapper.applyTo(t);
        ShimRegistry registry = new ShimRegistry();
        ServiceLoader.load(VersionShim.class).forEach(registry::register);
        for (VersionShim shim : registry.findShimChain("fabric", "1.20.1", "26.4")) shim.registerRedirects(t);
        t.setModSourceVersion("1.20.1");
        return t;
    }

    // Test179's zebra as Loom compiles it for 1.20.1: HorseEntity.playWalkSound(BlockSoundGroup) with a super call.
    private static byte[] intermediaryZebra(String name) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_FINAL, name, null, "net/minecraft/class_1498", null);
        MethodVisitor gallop = cw.visitMethod(Opcodes.ACC_PROTECTED, "method_6761", "(Lnet/minecraft/class_2498;)V", null, null);
        gallop.visitCode();
        gallop.visitVarInsn(Opcodes.ALOAD, 0);
        gallop.visitVarInsn(Opcodes.ALOAD, 1);
        gallop.visitMethodInsn(Opcodes.INVOKESPECIAL, "net/minecraft/class_1498", "method_6761", "(Lnet/minecraft/class_2498;)V", false);
        gallop.visitInsn(Opcodes.RETURN);
        gallop.visitMaxs(0, 0);
        gallop.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static boolean callsWith(MethodNode method, String owner, String desc) {
        for (AbstractInsnNode insn : method.instructions.toArray()) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(owner) && call.desc.equals(desc)) return true;
        }
        return false;
    }

    private static ClassNode read(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }
}
