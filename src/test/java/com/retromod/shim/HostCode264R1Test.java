/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.core.VersionShim;
import com.retromod.shim.common.LegacyBlockSetTypeBridge;
import com.retromod.shim.common.Mc26_3To26_4CoreMoves;
import com.retromod.shim.fabric.Fabric_26_3_to_26_4;
import com.retromod.shim.forge.Forge_26_3_to_26_4;
import com.retromod.shim.neoforge.NeoForge_26_3_to_26_4;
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
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.BasicVerifier;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A 26.3 mod's block set and wood types build, register, name and serialize through Retromod's rebuilt helpers on 26.4. */
class HostCode264R1Test {

    private static final String SET_TYPE = "net/minecraft/world/level/block/state/properties/BlockSetType";
    private static final String WOOD_TYPE = "net/minecraft/world/level/block/state/properties/WoodType";
    private static final String SENSITIVITY = SET_TYPE + "$PressurePlateSensitivity";
    private static final String SOUND_TYPE = "net/minecraft/world/level/block/SoundType";
    private static final String REBUILT_SOUND_TYPE = "com/retromod/legacyapi/minecraft/world/level/block/LegacySoundType";
    private static final String HELPERS = "com/retromod/legacyapi/minecraft/world/level/block/state/properties/";
    private static final String SET_HELPER = HELPERS + "LegacyBlockSetTypes";
    private static final String WOOD_HELPER = HELPERS + "LegacyWoodTypeRegistry";
    private static final String SOUNDS = "Lnet/minecraft/sounds/SoundEvent;".repeat(8);
    private static final String NAMED_SET = "(Ljava/lang/String;ZZZL" + SENSITIVITY + ";L" + SOUND_TYPE + ";" + SOUNDS + ")V";
    private static final String OLD_SET = "(Ljava/lang/String;ZL" + SOUND_TYPE + ";" + SOUNDS + ")V";

    private final String previousHost = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void reset() {
        RetromodVersion.TARGET_MC_VERSION = previousHost;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    void aNamedWoodenSetIsBuiltAndRegisteredThroughTheHelper() {
        RetromodTransformer t = on264();
        // BiomesOPlenty's set types: register(new BlockSetType("biomesoplenty:fir")).
        MethodNode run = transform(t, "mod/SetTypes", "()Ljava/lang/Object;", mv -> {
            construct(mv, SET_TYPE, "(Ljava/lang/String;)V", () -> mv.visitLdcInsn("biomesoplenty:fir"));
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, SET_TYPE, "register", "(L" + SET_TYPE + ";)L" + SET_TYPE + ";", false);
            mv.visitInsn(Opcodes.ARETURN);
        });

        assertEquals(List.of(SET_HELPER + ".create", SET_HELPER + ".register"), calls(run));
        assertFalse(builds(run, SET_TYPE), "26.4 has no named constructor to call");
        assertHelpersHave(t, run);
        analyze(run);
    }

    @Test
    void the26_3NamedConstructorReachesTheHelperWithTheRebuiltSoundType() {
        RetromodTransformer t = on264();
        MethodNode run = transform(t, "mod/NamedSet", "()Ljava/lang/Object;", mv -> {
            construct(mv, SET_TYPE, NAMED_SET, () -> {
                mv.visitLdcInsn("biomesoplenty:maple");
                for (int i = 0; i < 3; i++) mv.visitInsn(Opcodes.ICONST_1);
                mv.visitFieldInsn(Opcodes.GETSTATIC, SENSITIVITY, "EVERYTHING", "L" + SENSITIVITY + ";");
                mv.visitFieldInsn(Opcodes.GETSTATIC, SOUND_TYPE, "CHERRY_WOOD", "L" + SOUND_TYPE + ";");
                for (int i = 0; i < 8; i++) mv.visitInsn(Opcodes.ACONST_NULL);
            });
            mv.visitInsn(Opcodes.ARETURN);
        });

        MethodInsnNode create = onlyCall(run, SET_HELPER, "create");
        assertEquals("(Ljava/lang/String;ZZZL" + SENSITIVITY + ";L" + REBUILT_SOUND_TYPE + ";" + SOUNDS + ")L" + SET_TYPE + ";",
                create.desc, "the sound type arrives as the rebuilt class, which knows its sound set key");
        assertFalse(builds(run, SET_TYPE));
        assertHelpersHave(t, run);
        analyze(run);
    }

    @Test
    void a1_20_1SetTypeStillBuildsOn26_4() {
        RetromodTransformer t = on264();
        MethodNode run = transform(t, "mod/OldSet", "()Ljava/lang/Object;", mv -> {
            construct(mv, SET_TYPE, OLD_SET, () -> {
                mv.visitLdcInsn("mymod:ebony");
                mv.visitInsn(Opcodes.ICONST_1);
                mv.visitFieldInsn(Opcodes.GETSTATIC, SOUND_TYPE, "WOOD", "L" + SOUND_TYPE + ";");
                for (int i = 0; i < 8; i++) mv.visitInsn(Opcodes.ACONST_NULL);
            });
            mv.visitInsn(Opcodes.ARETURN);
        });

        onlyCall(run, SET_HELPER, "create");
        assertFalse(builds(run, SET_TYPE), "the 1.20.1 constructor is gone too");
        assertHelpersHave(t, run);
        analyze(run);
    }

    @Test
    void nameAndSoundTypeReadsGoToTheHelper() {
        RetromodTransformer t = on264();
        // Polytone reads both from every set type it lists.
        MethodNode run = transform(t, "mod/SetReader", "(L" + SET_TYPE + ";)Ljava/lang/Object;", mv -> {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, SET_TYPE, "name", "()Ljava/lang/String;", false);
            mv.visitInsn(Opcodes.POP);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, SET_TYPE, "soundType", "()L" + SOUND_TYPE + ";", false);
            mv.visitInsn(Opcodes.ARETURN);
        });

        assertEquals(List.of(SET_HELPER + ".name", SET_HELPER + ".soundType"), calls(run));
        assertEquals(Opcodes.INVOKESTATIC, onlyCall(run, SET_HELPER, "soundType").getOpcode());
        assertHelpersHave(t, run);
        analyze(run);
    }

    @Test
    void registryValuesAndCodecGoToTheHelpersForBothTypes() {
        RetromodTransformer t = on264();
        for (String[] type : new String[][] {{SET_TYPE, SET_HELPER}, {WOOD_TYPE, WOOD_HELPER}}) {
            String owner = type[0];
            MethodNode run = transform(t, "mod/Registry", "(L" + owner + ";)Ljava/lang/Object;", mv -> {
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, owner, "register", "(L" + owner + ";)L" + owner + ";", false);
                mv.visitInsn(Opcodes.POP);
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, owner, "values", "()Ljava/util/stream/Stream;", false);
                mv.visitInsn(Opcodes.POP);
                // Kiwi reads both codecs for its data-driven blocks.
                mv.visitFieldInsn(Opcodes.GETSTATIC, owner, "CODEC", "Lcom/mojang/serialization/Codec;");
                mv.visitInsn(Opcodes.ARETURN);
            });

            assertEquals(List.of(type[1] + ".register", type[1] + ".values", type[1] + ".codec"), calls(run), owner);
            assertHelpersHave(t, run);
            analyze(run);
        }
    }

    @Test
    void theRebuiltHelpersNeverCallTheMembersTheyReplace() {
        RetromodTransformer t = on264();
        Map<String, byte[]> forHost = t.getSyntheticClassesForHost();
        for (String helper : List.of(SET_HELPER, WOOD_HELPER)) {
            ClassNode node = read(forHost.get(helper));
            for (MethodNode method : node.methods) {
                for (AbstractInsnNode insn : method.instructions) {
                    if (!(insn instanceof MethodInsnNode call)) continue;
                    if (!call.owner.equals(SET_TYPE) && !call.owner.equals(WOOD_TYPE)) continue;
                    assertFalse(List.of("register", "values", "soundType").contains(call.name)
                            || call.owner.equals(SET_TYPE) && call.name.equals("name"),
                            helper + "." + method.name + " calls the removed " + call.owner + "." + call.name);
                }
            }
        }
    }

    @Test
    void only26_4ShimsRegisterTheRebuiltSetTypes() {
        // Every loader reaches the helpers through its own 26.3 to 26.4 shim, which a 26.3 host never registers.
        for (VersionShim shim : List.of(new Fabric_26_3_to_26_4(), new Forge_26_3_to_26_4(), new NeoForge_26_3_to_26_4())) {
            assertEquals("26.4", shim.getTargetVersion(), shim.getShimName());
            assertTrue(RetromodVersion.mcVersionExceeds(shim.getTargetVersion(), "26.3"), shim.getShimName());
        }
    }

    @Test
    void a26_3HostKeepsTheModsOwnSetTypeCalls() {
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        RetromodTransformer t = RetromodTransformer.getInstance();
        t.clearRedirectsForTesting();
        LegacyBlockSetTypeBridge.register(t);
        MethodNode run = transform(t, "mod/SetTypes263", "()Ljava/lang/Object;", mv -> {
            construct(mv, SET_TYPE, "(Ljava/lang/String;)V", () -> mv.visitLdcInsn("biomesoplenty:fir"));
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, SET_TYPE, "register", "(L" + SET_TYPE + ";)L" + SET_TYPE + ";", false);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, SET_TYPE, "name", "()Ljava/lang/String;", false);
            mv.visitInsn(Opcodes.ARETURN);
        });

        assertEquals(List.of(SET_TYPE + ".<init>", SET_TYPE + ".register", SET_TYPE + ".name"), calls(run));
        assertTrue(builds(run, SET_TYPE), "26.3 still has the named constructor");
    }

    private static RetromodTransformer on264() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        RetromodTransformer t = RetromodTransformer.getInstance();
        t.clearRedirectsForTesting();
        Mc26_3To26_4CoreMoves.register(t);
        return t;
    }

    /** Each call into a rebuilt helper names a public static method the helper has, with that exact descriptor. */
    private static void assertHelpersHave(RetromodTransformer t, MethodNode run) {
        for (AbstractInsnNode insn : run.instructions) {
            if (!(insn instanceof MethodInsnNode call) || !call.owner.startsWith(HELPERS)) continue;
            byte[] helper = t.getSyntheticClasses().get(call.owner);
            assertNotNull(helper, call.owner + " is registered for the mod");
            MethodNode target = read(helper).methods.stream()
                    .filter(m -> m.name.equals(call.name) && m.desc.equals(call.desc)).findFirst()
                    .orElseThrow(() -> new AssertionError(call.owner + " has no " + call.name + call.desc));
            assertTrue((target.access & Opcodes.ACC_STATIC) != 0 && (target.access & Opcodes.ACC_PUBLIC) != 0,
                    call.name + call.desc + " is public and static");
        }
    }

    private static void construct(MethodVisitor mv, String owner, String desc, Runnable args) {
        mv.visitTypeInsn(Opcodes.NEW, owner);
        mv.visitInsn(Opcodes.DUP);
        args.run();
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, owner, "<init>", desc, false);
    }

    private static MethodNode transform(RetromodTransformer t, String name, String desc, Consumer<MethodVisitor> body) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, name, null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "run", desc, null, null);
        mv.visitCode();
        body.accept(mv);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        ClassNode node = read(t.transformClass(cw.toByteArray(), name));
        return node.methods.stream().filter(m -> m.name.equals("run")).findFirst()
                .orElseThrow(() -> new AssertionError(name + " lost its run method"));
    }

    private static ClassNode read(byte[] bytes) {
        assertNotNull(bytes, "the class is registered");
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static List<String> calls(MethodNode method) {
        List<String> calls = new ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call) calls.add(call.owner + "." + call.name);
        }
        return calls;
    }

    private static MethodInsnNode onlyCall(MethodNode method, String owner, String name) {
        List<MethodInsnNode> found = new ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(owner) && call.name.equals(name)) found.add(call);
        }
        assertEquals(1, found.size(), method.name + " calls " + owner + "." + name + " once: " + calls(method));
        return found.get(0);
    }

    private static boolean builds(MethodNode method, String type) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof TypeInsnNode alloc && alloc.getOpcode() == Opcodes.NEW && alloc.desc.equals(type)) return true;
        }
        return false;
    }

    /** Stack heights and basic value kinds only: Minecraft is not on the test classpath for a full check. */
    private static void analyze(MethodNode method) {
        try {
            new Analyzer<>(new BasicVerifier()).analyze("mod/Analyzed", method);
        } catch (AnalyzerException e) {
            throw new AssertionError(method.name + method.desc + ": " + e.getMessage(), e);
        }
    }
}
