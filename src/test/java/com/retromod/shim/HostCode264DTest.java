/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.shim.common.LegacyFluidBuckets264;
import com.retromod.shim.common.LegacySlotSection264Adapter;
import com.retromod.shim.neoforge.LegacyNeoForgeClient264;
import com.retromod.util.McReflect;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.BasicVerifier;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** On 26.4 Retromod's rebuilt NeoForge slots, fluid helpers and client event reads reach the members 26.4 has. */
class HostCode264DTest {

    private static final String SLOT = "net/minecraft/world/inventory/Slot";
    private static final String SECTION = SLOT + "$Section";
    private static final String COPY_SLOT = "net/neoforged/neoforge/world/inventory/StackCopySlot";
    private static final String OLD_SLOT = "(Lnet/minecraft/world/Container;III)V";
    private static final String FLUID = "net/minecraft/world/level/material/Fluid";
    private static final String EVENT = "net/neoforged/neoforge/client/event/";
    private static final String PROBE = "com/retromod/generated/HostCode264DProbe";

    private final String previousHost = RetromodVersion.TARGET_MC_VERSION;
    private final boolean previousNeoForge = McReflect.isForceNeoForge();

    @AfterEach
    void reset() {
        RetromodVersion.TARGET_MC_VERSION = previousHost;
        McReflect.setForceNeoForge(previousNeoForge);
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    private static RetromodTransformer on(String host) {
        RetromodVersion.TARGET_MC_VERSION = host;
        RetromodTransformer t = RetromodTransformer.getInstance();
        t.clearRedirectsForTesting();
        return t;
    }

    @Test
    void aRebuiltSlotPassesTheContainerSectionOn264() {
        RetromodTransformer t = on("26.4");
        t.registerSyntheticClass(PROBE, subclass(PROBE, SLOT, OLD_SLOT, mv -> {
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitInsn(Opcodes.ICONST_0);
        }));
        t.registerAlsoForHostCode(() -> LegacySlotSection264Adapter.register(t));

        MethodNode init = method(read(t.getSyntheticClassesForHost().get(PROBE)), "<init>");
        MethodInsnNode call = lastCall(init, SLOT, "<init>");
        assertEquals("(Lnet/minecraft/world/Container;IIIL" + SECTION + ";)V", call.desc, "26.4 slots take a section");
        assertTrue(call.getPrevious() instanceof FieldInsnNode section && section.owner.equals(SECTION) && section.name.equals("CONTAINER"),
                "the section is the container one, as a mod's old slot gets");
        analyze(PROBE, init);
        assertEquals(OLD_SLOT, lastCall(method(read(t.getSyntheticClasses().get(PROBE)), "<init>"), SLOT, "<init>").desc,
                "the registered bytes stay as compiled for older hosts");
    }

    @Test
    void aRebuiltCopySlotPassesTheContainerSectionOn264() {
        byte[] copySlot = subclass(PROBE, COPY_SLOT, "(III)V", mv -> {
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitInsn(Opcodes.ICONST_0);
        });

        MethodNode init = method(read(LegacySlotSection264Adapter.apply(copySlot)), "<init>");
        assertEquals("(IIIL" + SECTION + ";)V", lastCall(init, COPY_SLOT, "<init>").desc);
        analyze(PROBE, init);
    }

    @Test
    void aClassWithoutAnOldSlotCallIsLeftAlone() {
        byte[] plain = probe("()V", mv -> mv.visitInsn(Opcodes.RETURN));
        assertSame(plain, LegacySlotSection264Adapter.apply(plain));
    }

    @Test
    void aModsCopySlotTakesTheSectionToo() {
        RetromodTransformer t = on("26.4");
        t.registerAlsoForHostCode(() -> LegacySlotSection264Adapter.register(t));
        byte[] mod = subclass("mod/TankSlot", COPY_SLOT, "(III)V", mv -> {
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitInsn(Opcodes.ICONST_0);
        });

        MethodNode init = method(read(t.transformClass(mod, "mod/TankSlot")), "<init>");
        assertEquals("(IIIL" + SECTION + ";)V", lastCall(init, COPY_SLOT, "<init>").desc);
    }

    @Test
    void anOldBucketReadGoesToTheBucketKeyOn264() {
        RetromodTransformer t = on("26.4");
        t.registerSyntheticClass(PROBE, probe("(L" + FLUID + ";)Ljava/lang/Object;", mv -> {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, FLUID, "getBucket", "()Lnet/minecraft/world/item/Item;", false);
            mv.visitInsn(Opcodes.ARETURN);
        }));
        t.registerAlsoForHostCode(() -> LegacyFluidBuckets264.register(t));

        MethodInsnNode call = lastCall(method(read(t.getSyntheticClassesForHost().get(PROBE)), "run"),
                LegacyFluidBuckets264.HELPER, "getBucket");
        assertEquals(Opcodes.INVOKESTATIC, call.getOpcode(), "the fluid becomes the helper's argument");
        MethodNode helper = method(read(t.getSyntheticClasses().get(LegacyFluidBuckets264.HELPER)), "getBucket");
        assertEquals("()Lnet/minecraft/resources/ResourceKey;", lastCall(helper, FLUID, "getBucket").desc,
                "the helper reads 26.4's bucket key");
        lastCall(helper, "net/minecraft/core/DefaultedRegistry", "getValue");
        analyze(LegacyFluidBuckets264.HELPER, helper);
    }

    @Test
    void neoForgeGuiAndScreenReadsGoToTheGraphicsExtractorOn264() {
        RetromodTransformer t = on("26.4");
        McReflect.setForceNeoForge(true);
        String tracker = "()Lnet/minecraft/client/DeltaTracker;";
        t.registerSyntheticClass(PROBE, probe("(Ljava/lang/Object;)V", mv -> {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, EVENT + "ScreenEvent$Render$Post", "getMouseX", "()I", false);
            mv.visitInsn(Opcodes.POP);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, EVENT + "RenderGuiEvent", "getPartialTick", tracker, false);
            mv.visitInsn(Opcodes.POP);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, EVENT + "CustomizeGuiOverlayEvent", "getPartialTick", tracker, false);
            mv.visitInsn(Opcodes.POP);
            mv.visitInsn(Opcodes.RETURN);
        }));
        t.registerAlsoForHostCode(() -> LegacyNeoForgeClient264.register(t));

        List<String> calls = calls(method(read(t.getSyntheticClassesForHost().get(PROBE)), "run"));
        String members = LegacyNeoForgeClient264.MEMBERS;
        assertEquals(List.of(members + ".screenMouseX", members + ".guiDeltaTracker", members + ".overlayDeltaTracker"), calls);
    }

    @Test
    void anOldFluidModelRegistrationTakesTheFluidFirstOn264() {
        RetromodTransformer t = on("26.4");
        McReflect.setForceNeoForge(true);
        String model = "Lnet/minecraft/client/renderer/block/FluidModel$Unbaked;";
        t.registerSyntheticClass(PROBE, probe("(L" + EVENT + "RegisterFluidModelsEvent;" + model + "L" + FLUID + ";)V", mv -> {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitVarInsn(Opcodes.ALOAD, 2);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, EVENT + "RegisterFluidModelsEvent", "register",
                    "(" + model + "L" + FLUID + ";)V", false);
            mv.visitInsn(Opcodes.RETURN);
        }));
        t.registerAlsoForHostCode(() -> LegacyNeoForgeClient264.register(t));

        MethodInsnNode call = lastCall(method(read(t.getSyntheticClassesForHost().get(PROBE)), "run"),
                LegacyNeoForgeClient264.MEMBERS, "register");
        assertEquals(Opcodes.INVOKESTATIC, call.getOpcode());
    }

    @Test
    void theOldClientFluidExtensionIsThe264OneOnNeoForgeOnly() {
        String old = "net/neoforged/neoforge/client/extensions/common/IClientFluidTypeExtensions";
        RetromodTransformer t = on("26.4");
        new com.retromod.shim.neoforge.NeoForge_26_3_to_26_4().registerRedirects(t);
        assertEquals("net/neoforged/neoforge/client/extensions/common/IClientFluidExtensions", t.getClassRedirects().get(old));

        RetromodTransformer other = on("26.4");
        new com.retromod.shim.fabric.Fabric_26_3_to_26_4().registerRedirects(other);
        assertNull(other.getClassRedirects().get(old), "the Fabric chain has no NeoForge client classes to move");
    }

    /** A Retromod-style class with one static {@code run} method whose body {@code body} writes. */
    private static byte[] probe(String desc, Consumer<MethodVisitor> body) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, PROBE, null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "run", desc, null, null);
        mv.visitCode();
        body.accept(mv);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** {@code class name extends base { name() { super(args...); } }}, with {@code superDesc} as compiled against 26.3. */
    private static byte[] subclass(String name, String base, String superDesc, Consumer<MethodVisitor> args) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, name, null, base, null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        args.accept(mv);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, base, "<init>", superDesc, false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static ClassNode read(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst()
                .orElseThrow(() -> new AssertionError(node.name + " has no method " + name));
    }

    private static List<String> calls(MethodNode method) {
        List<String> calls = new ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call) calls.add(call.owner + "." + call.name);
        }
        return calls;
    }

    private static MethodInsnNode lastCall(MethodNode method, String owner, String name) {
        MethodInsnNode last = null;
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(owner) && call.name.equals(name)) last = call;
        }
        if (last == null) throw new AssertionError(method.name + " never calls " + owner + "." + name);
        return last;
    }

    /** Stack heights and basic value kinds only: Minecraft is not on the test classpath for a full check. */
    private static void analyze(String owner, MethodNode method) {
        try {
            new Analyzer<>(new BasicVerifier()).analyze(owner, method);
        } catch (AnalyzerException e) {
            throw new AssertionError(method.name + method.desc + ": " + e.getMessage(), e);
        }
    }
}
