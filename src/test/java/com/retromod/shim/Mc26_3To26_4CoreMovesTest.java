/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.core.VersionShim;
import com.retromod.legacyapi.minecraft.util.LegacyMth;
import com.retromod.shim.common.GuiToHudHopSynthetic;
import com.retromod.shim.common.LegacyBlockSoundEvents264;
import com.retromod.shim.common.LegacyGuiExtract264Adapter;
import com.retromod.shim.common.LegacyMembers264;
import com.retromod.shim.common.LegacyTabTitle264Adapter;
import com.retromod.shim.common.Mc26_2To26_3CoreMoves;
import com.retromod.shim.common.Mc26_3To26_4CoreMoves;
import com.retromod.shim.fabric.Fabric_26_2_to_26_3;
import com.retromod.shim.fabric.Fabric_26_3_to_26_4;
import com.retromod.shim.forge.Forge_26_3_to_26_4;
import com.retromod.shim.neoforge.LegacyNeoForge264Bridge;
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
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.BasicVerifier;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Minecraft 26.4 moved some render classes back to their 26.2 names and reshaped GUI, text and command members. */
class Mc26_3To26_4CoreMovesTest {

    private static final String PIPELINE_263 = "com/mojang/renderpearl/api/pipeline/RenderPipeline";
    private static final String PIPELINE = "com/mojang/blaze3d/pipeline/RenderPipeline";
    private static final String GUI = "net/minecraft/client/gui/GuiGraphicsExtractor";

    @AfterEach
    void clearRedirects() {
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    private static Map<String, String> chainMoves(boolean newerFirst) {
        RetromodTransformer t = RetromodTransformer.getInstance();
        t.clearRedirectsForTesting();
        if (newerFirst) {
            Mc26_3To26_4CoreMoves.register(t);
            Mc26_2To26_3CoreMoves.register(t);
        } else {
            Mc26_2To26_3CoreMoves.register(t);
            Mc26_3To26_4CoreMoves.register(t);
        }
        return Map.copyOf(t.getClassRedirects());
    }

    @Test
    void aClassMovedBackEndsAtItsRestoredNameWhicheverShimRegistersFirst() {
        for (boolean newerFirst : new boolean[] {false, true}) {
            Map<String, String> moves = chainMoves(newerFirst);
            assertNull(moves.get(PIPELINE), "a 26.2 mod's RenderPipeline is already the 26.4 class");
            assertEquals(PIPELINE, moves.get(PIPELINE_263), "a 26.3 mod's RenderPipeline moves back");
            assertEquals("com/mojang/blaze3d/vertex/VertexFormat", moves.get("com/mojang/renderpearl/api/vertex/VertexFormat"));
            assertNull(moves.get("com/mojang/blaze3d/vertex/VertexFormat"));
            // Classes 26.4 left in renderpearl keep the 26.3 move.
            assertEquals("com/mojang/renderpearl/api/pipeline/PrimitiveTopology", moves.get("com/mojang/blaze3d/PrimitiveTopology"));
        }
        assertEquals(chainMoves(false), chainMoves(true), "registration order does not change the result");
    }

    @Test
    void noRedirectChainLoopsBackOnItself() {
        Map<String, String> moves = chainMoves(false);
        for (String start : moves.keySet()) {
            Set<String> seen = new HashSet<>();
            String current = start;
            while (current != null && seen.add(current)) current = moves.get(current);
            assertNull(current, "redirects from " + start + " loop back through " + seen);
        }
    }

    @Test
    void theVanillaMovesAreRegistered() {
        Map<String, String> moves = chainMoves(false);
        assertEquals("net/minecraft/client/renderer/pipeline/RenderPipelines", moves.get("net/minecraft/client/renderer/RenderPipelines"));
        assertEquals("net/minecraft/client/resources/server/DownloadQueue", moves.get("net/minecraft/server/packs/DownloadQueue"));
        assertEquals("net/minecraft/util/crypto/CryptException", moves.get("net/minecraft/util/CryptException"));
        assertEquals("net/minecraft/client/gui/components/AbstractCycleButton$OnValueChange",
                moves.get("net/minecraft/client/gui/components/CycleButton$OnValueChange"));
    }

    @Test
    void clampKeepsTheOldForgivingOrder() {
        // Math.clamp throws when min is above max; the rebuilt clamp checks min first, then max.
        assertEquals(3, LegacyMth.clamp(0, 3, 1), "a value below min gives min");
        assertEquals(1, LegacyMth.clamp(5, 3, 1), "a value at or above min gives the smaller of it and max");
        assertEquals(2.0, LegacyMth.clamp(2.0, 1.0, 4.0));
        assertEquals(4L, LegacyMth.clamp(9L, 1L, 4L));
        assertEquals(1.0f, LegacyMth.clamp(-3.0f, 1.0f, 4.0f));
    }

    @Test
    void guiDrawsWithAnOldPipelineGoThroughTheConvertingHelper() {
        RetromodTransformer t = RetromodTransformer.getInstance();
        t.clearRedirectsForTesting();
        Mc26_3To26_4CoreMoves.register(t);
        String desc = "(L" + PIPELINE_263 + ";Lnet/minecraft/resources/Identifier;IIFFIIII)V";
        boolean found = t.getMethodRedirects().entrySet().stream().anyMatch(e -> e.getKey().owner().equals(GUI)
                && e.getKey().name().equals("blit") && e.getKey().desc().equals(desc)
                && e.getValue().owner().endsWith("LegacyGuiPipelines"));
        assertTrue(found, "blit with a 26.3 RenderPipeline reaches LegacyGuiPipelines");
    }

    @Test
    void oldSoundTypeCallsReachTheRebuiltSoundType() {
        RetromodTransformer t = RetromodTransformer.getInstance();
        t.clearRedirectsForTesting();
        Mc26_3To26_4CoreMoves.register(t);
        String rebuilt = "com/retromod/legacyapi/minecraft/world/level/block/LegacySoundType";
        assertEquals(rebuilt, t.getClassRedirects().get("net/minecraft/world/level/block/SoundType"));
        String properties = "net/minecraft/world/level/block/state/BlockBehaviour$Properties";
        assertTrue(redirectsTo(t, properties, "sound", "(Lnet/minecraft/world/level/block/SoundType;)L" + properties + ";", rebuilt),
                "properties.sound(SoundType) keeps the block's sound set");
        assertTrue(redirectsTo(t, "net/minecraft/world/level/block/state/BlockState", "getSoundType",
                "()Lnet/minecraft/world/level/block/SoundType;", rebuilt), "state.getSoundType() reads the state's set");
    }

    @Test
    void theRebuiltSoundTypeKeepsEveryOldConstant() throws java.io.IOException {
        ClassNode node;
        try (java.io.InputStream in = Mc26_3To26_4CoreMovesTest.class.getResourceAsStream(
                "/com/retromod/legacyapi/minecraft/world/level/block/LegacySoundType.class")) {
            assertNotNull(in, "the rebuilt SoundType is on the test class path");
            node = read(in.readAllBytes());
        }
        Set<String> constants = new HashSet<>();
        node.fields.stream().filter(f -> (f.access & Opcodes.ACC_STATIC) != 0 && f.desc.equals("L" + node.name + ";"))
                .forEach(f -> constants.add(f.name));
        assertEquals(131, constants.size(), "26.3 declared 131 SoundType constants");
        for (String name : List.of("EMPTY", "WOOD", "STONE", "AMETHYST", "TWISTING_VINES", "NETHER_WOOD_HANGING_SIGN")) {
            assertTrue(constants.contains(name), name);
        }
    }

    @Test
    void aRemovedBlockSoundEventReadsItsSlotOfTheMaterialsCollection() {
        ClassNode getters = read(LegacyBlockSoundEvents264.generate());
        MethodNode woodBreak = method(getters, "WOOD_BREAK", "()Lnet/minecraft/sounds/SoundEvent;");
        assertNotNull(woodBreak, "SoundEvents.WOOD_BREAK has a stand-in");
        assertTrue(calls(woodBreak, "net/minecraft/world/level/block/sounds/BlockSoundCollection", "breakSound"));
        // 26.4 still declares these, so the real field must win.
        assertNull(method(getters, "CROP_BREAK", "()Lnet/minecraft/sounds/SoundEvent;"));
        assertNull(method(getters, "NETHER_WART_BREAK", "()Lnet/minecraft/sounds/SoundEvent;"));
    }

    @Test
    void anOldTabKeepsTheTitleItPassedToItsSuperConstructor() {
        String tab = "test/OldTab";
        String grid = "net/minecraft/client/gui/components/tabs/GridLayoutTab";
        String component = "Lnet/minecraft/network/chat/Component;";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, tab, null, grid, null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(" + component + ")V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, grid, "<init>", "(" + component + ")V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();

        ClassNode adapted = read(LegacyTabTitle264Adapter.apply(cw.toByteArray()));
        MethodNode init = method(adapted, "<init>", "(" + component + ")V");
        String tabs = "com/retromod/legacyapi/minecraft/client/gui/components/tabs/LegacyTabs";
        assertTrue(calls(init, tabs, "stashTitle") && calls(init, tabs, "claimTitle"), "the title is handed over and claimed");
        assertTrue(calls(init, grid, "<init>", "()V"), "the host's constructor takes no title");
        assertFalse(calls(init, grid, "<init>", "(" + component + ")V"));
        assertNotNull(method(adapted, "getTabTitle", "()" + component), "calls naming the tab's class still find its title");
        assertVerifies(LegacyTabTitle264Adapter.apply(cw.toByteArray()));
    }

    @Test
    void theHoveredSlotAndRegistryReadsAreBridged() {
        RetromodTransformer t = RetromodTransformer.getInstance();
        t.clearRedirectsForTesting();
        Mc26_3To26_4CoreMoves.register(t);
        assertTrue(redirectsTo(t, "net/minecraft/commands/CommandSourceStack", "registryAccess",
                "()Lnet/minecraft/core/RegistryAccess;", "com/retromod/generated/LegacyMembers264"));
        assertTrue(redirectsTo(t, "net/minecraft/network/RegistryFriendlyByteBuf", "registryAccess",
                "()Lnet/minecraft/core/RegistryAccess;", "com/retromod/generated/LegacyMembers264"));
        assertTrue(redirectsTo(t, "net/minecraft/world/item/DyeColor", "getTextureDiffuseColor", "()I",
                "com/retromod/legacyapi/minecraft/world/item/LegacyDyeColors"));
        assertTrue(redirectsTo(t, "net/minecraft/client/gui/components/tabs/Tab", "getTabTitle",
                "()Lnet/minecraft/network/chat/Component;",
                "com/retromod/legacyapi/minecraft/client/gui/components/tabs/LegacyTabs"));
    }

    @Test
    void anOldArgumentFactoryCallKeepsTheBrigadierTypeWithoutACastBack() {
        RetromodTransformer t = RetromodTransformer.getInstance();
        t.clearRedirectsForTesting();
        Mc26_3To26_4CoreMoves.register(t);
        String entityArgument = "net/minecraft/commands/arguments/EntityArgument";
        String argumentType = "com/mojang/brigadier/arguments/ArgumentType";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "test/OldCommand", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "target", "()L" + argumentType + ";", null, null);
        mv.visitCode();
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, entityArgument, "player", "()L" + entityArgument + ";", false);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();

        MethodNode target = method(read(t.transformClass(cw.toByteArray(), "test/OldCommand")), "target", "()L" + argumentType + ";");
        assertTrue(calls(target, entityArgument, "player", "()L" + argumentType + ";"), "the call takes 26.4's descriptor");
        // 26.4 returns a brigadier wrapper, so a cast back to EntityArgument would always fail.
        boolean castsBack = false;
        for (AbstractInsnNode insn : target.instructions) {
            if (insn.getOpcode() == Opcodes.CHECKCAST) castsBack = true;
        }
        assertFalse(castsBack, "no cast back to the old argument class");
    }

    @Test
    void theHudHopDrawsWithTheExtractorAloneOn26_4() {
        String previous = RetromodVersion.TARGET_MC_VERSION;
        try {
            String pass = "extractRenderState";
            String extractor = "(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V";
            String withDelta = "(Lnet/minecraft/client/gui/Gui;Lnet/minecraft/client/gui/GuiGraphicsExtractor;"
                    + "Lnet/minecraft/client/DeltaTracker;)V";
            RetromodVersion.TARGET_MC_VERSION = "26.4";
            MethodNode hop = method(read(GuiToHudHopSynthetic.generate()), pass, withDelta);
            assertTrue(calls(hop, "net/minecraft/client/gui/Hud", pass, extractor), "26.4 draws the HUD from the extractor");
            RetromodVersion.TARGET_MC_VERSION = "26.3";
            hop = method(read(GuiToHudHopSynthetic.generate()), pass, withDelta);
            assertFalse(calls(hop, "net/minecraft/client/gui/Hud", pass, extractor), "26.3 still passes the delta tracker");
        } finally {
            RetromodVersion.TARGET_MC_VERSION = previous;
        }
    }

    private static boolean redirectsTo(RetromodTransformer t, String owner, String name, String desc, String target) {
        return t.getMethodRedirects().entrySet().stream().anyMatch(e -> e.getKey().owner().equals(owner)
                && e.getKey().name().equals(name) && e.getKey().desc().equals(desc) && e.getValue().owner().equals(target));
    }

    @Test
    void theGeneratedHelpersVerify() {
        assertVerifies(LegacyMembers264.generateHelper());
        assertVerifies(LegacyMembers264.generateConstantFunction());
        assertVerifies(LegacyBlockSoundEvents264.generate());
        assertVerifies(LegacyNeoForge264Bridge.generateHelper());
    }

    @Test
    void everyLoaderHasThe26_3To26_4StepAndThe26_4AliasesResolve() {
        ShimRegistry registry = new ShimRegistry();
        registry.register(new Fabric_26_2_to_26_3());
        registry.register(new Fabric_26_3_to_26_4());
        registry.register(new NeoForge_26_3_to_26_4());
        registry.register(new Forge_26_3_to_26_4());
        List<VersionShim> chain = registry.findShimChain("fabric", "26.2", "26.4");
        assertEquals(2, chain.size());
        assertEquals("26.4", chain.get(1).getTargetVersion());
        assertEquals(1, registry.findShimChain("neoforge", "26.3", "26.4").size());
        assertEquals(1, registry.findShimChain("forge", "26.3", "26.4").size());
        assertEquals("26.4", ShimRegistry.resolveVersion("26.4-rc-2"));
        assertEquals("26.4", ShimRegistry.resolveVersion("26.4-pre-3"));
        assertEquals("26.4", ShimRegistry.resolveVersion("26.4.0"));
    }

    @Test
    void anOldRenderOverrideGetsTheNewMethodAndItsSuperCallDropsTheMouseAndTick() {
        String screen = "test/OldScreen";
        String oldDesc = "(L" + GUI + ";IIF)V";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, screen, null, "net/minecraft/client/gui/screens/Screen", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "extractRenderState", oldDesc, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitVarInsn(Opcodes.ILOAD, 2);
        mv.visitVarInsn(Opcodes.ILOAD, 3);
        mv.visitVarInsn(Opcodes.FLOAD, 4);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "net/minecraft/client/gui/screens/Screen", "extractRenderState", oldDesc, false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();

        ClassNode adapted = read(LegacyGuiExtract264Adapter.apply(cw.toByteArray()));
        MethodNode bridge = method(adapted, "extractRenderState", "(L" + GUI + ";)V");
        assertNotNull(bridge, "the host's one-argument render reaches the old override");
        assertTrue(calls(bridge, GUI, "mouseX") && calls(bridge, GUI, "partialTicks"), "the bridge reads the mouse and tick");
        MethodNode old = method(adapted, "extractRenderState", oldDesc);
        assertTrue(calls(old, "net/minecraft/client/gui/screens/Screen", "extractRenderState", "(L" + GUI + ";)V"),
                "the old super call reaches the host's new method");
        assertFalse(calls(old, "net/minecraft/client/gui/screens/Screen", "extractRenderState", oldDesc));
    }

    // The basic verifier checks stack and local shapes without loading Minecraft classes, which are not on the test path.
    private static void assertVerifies(byte[] bytes) {
        ClassNode node = read(bytes);
        for (MethodNode method : node.methods) {
            try {
                new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
            } catch (AnalyzerException e) {
                throw new AssertionError(node.name + "." + method.name + method.desc + ": " + e.getMessage(), e);
            }
        }
    }

    private static ClassNode read(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name, String desc) {
        return node.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(desc)).findFirst().orElse(null);
    }

    private static boolean calls(MethodNode method, String owner, String name) {
        return calls(method, owner, name, null);
    }

    private static boolean calls(MethodNode method, String owner, String name, String desc) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(owner) && call.name.equals(name)
                    && (desc == null || call.desc.equals(desc))) {
                return true;
            }
        }
        return false;
    }
}
