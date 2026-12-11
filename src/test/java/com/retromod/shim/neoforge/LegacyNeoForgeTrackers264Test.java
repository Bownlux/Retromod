/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipFile;

import static com.retromod.shim.neoforge.LegacyNeoForgeTrackers264.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** NeoForge 26.3 HUD layers and item overlays still draw on 26.4, which calls them without the frame's delta tracker. */
class LegacyNeoForgeTrackers264Test {

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        transformer.clearRedirectsForTesting();
    }

    @Test
    void onlyAHostWhoseLayerTakesJustTheGraphicsTakesTheRepair() throws Exception {
        assertTrue(hostDropsTracker(layer(NEW_RENDER)), "NeoForge 26.4");
        assertFalse(hostDropsTracker(layer(OLD_RENDER)), "NeoForge 26.3");
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        assertTrue(hostDropsTracker(null), "an offline 26.4 target");
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        assertFalse(hostDropsTracker(null), "an offline 26.3 target");

        Path work = Path.of(System.getProperty("user.home"), "Development/Minecraft/RetroMod/.retromod-work/issuetest/v264");
        Path neo263 = work.resolve("h263neo/neoforge-26.3.0.43-beta-universal.jar");
        Path neo264 = work.resolve("h264neo/neoforge-26.4.0.0-beta-universal.jar");
        Assumptions.assumeTrue(Files.isRegularFile(neo263) && Files.isRegularFile(neo264), "no NeoForge host jars");
        assertFalse(hostDropsTracker(read(neo263)), "the real NeoForge 26.3 layer");
        assertTrue(hostDropsTracker(read(neo264)), "the real NeoForge 26.4 layer");
    }

    @Test
    void aClassWithTheOldMethodsGetsTheOnesNeoForgeCalls() throws Exception {
        ClassNode out = node(LegacyDroppedTrackerAdapter.apply(implementer(), (child, ancestor) -> true));

        MethodNode render = method(out, "render", NEW_RENDER);
        assertNotNull(render, "the HUD layer gets render(graphics)");
        assertEquals(List.of(HELPER + ".deltaTracker", "mod/Hud.render" + OLD_RENDER), calls(render));
        new Analyzer<>(new BasicVerifier()).analyze(out.name, render);
        MethodNode overlay = method(out, "renderFirstPersonOverlay", OLD_OVERLAY.replace("Lnet/minecraft/client/DeltaTracker;)", ")"));
        assertNotNull(overlay, "the item extension gets the 26.4 overlay");
        new Analyzer<>(new BasicVerifier()).analyze(out.name, overlay);

        byte[] unrelated = implementer();
        assertSame(unrelated, LegacyDroppedTrackerAdapter.apply(unrelated, (child, ancestor) -> false),
                "a class outside the two NeoForge types keeps its methods");
    }

    @Test
    void anOldLayerLambdaIsWrappedAndOldCallsGoToTheHelper() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        register(transformer, name -> null);
        assertTrue(transformer.isPostProcessEnabled(LegacyDroppedTrackerAdapter.FLAG));
        ClassNode out = node(transformer.transformClass(lambdaUser(), "mod/Layers.class"));

        List<String> calls = new ArrayList<>();
        for (MethodNode method : out.methods) calls.addAll(calls(method));
        assertTrue(calls.contains(HELPER + ".layer"), "the old lambda is wrapped in a 26.4 layer: " + calls);
        assertTrue(calls.contains(HELPER + ".render"), "an old call goes to the helper: " + calls);
        ClassNode helper = node(transformer.getSyntheticClasses().get(HELPER));
        for (String name : List.of("layer", "render", "renderFirstPersonOverlay", "deltaTracker")) {
            assertTrue(helper.methods.stream().anyMatch(m -> m.name.equals(name)), "the helper declares " + name);
        }
    }

    // ---- helpers ----

    private static ClassNode layer(String renderDesc) {
        ClassNode node = new ClassNode();
        node.name = GUI_LAYER;
        node.methods.add(new MethodNode(ACC_PUBLIC | ACC_ABSTRACT, "render", renderDesc, null, null));
        return node;
    }

    private static ClassNode read(Path jar) throws Exception {
        try (ZipFile zip = new ZipFile(jar.toFile()); InputStream in = zip.getInputStream(zip.getEntry(GUI_LAYER + ".class"))) {
            return node(in.readAllBytes());
        }
    }

    // A 26.3 class that is both a HUD layer and an item extension, with the old two methods.
    private static byte[] implementer() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V21, ACC_PUBLIC | ACC_SUPER, "mod/Hud", null, "java/lang/Object", new String[] {GUI_LAYER, ITEM_EXTENSIONS});
        for (String[] method : new String[][] {{"render", OLD_RENDER}, {"renderFirstPersonOverlay", OLD_OVERLAY}}) {
            MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, method[0], method[1], null, null);
            mv.visitCode();
            mv.visitInsn(RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    // A 26.3 mod that registers a layer as a lambda and calls another layer the old way.
    private static byte[] lambdaUser() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V21, ACC_PUBLIC | ACC_SUPER, "mod/Layers", null, "java/lang/Object", null);
        MethodVisitor body = cw.visitMethod(ACC_PRIVATE | ACC_STATIC | ACC_SYNTHETIC, "lambda$draw$0", OLD_RENDER, null, null);
        body.visitCode();
        body.visitInsn(RETURN);
        body.visitMaxs(0, 0);
        body.visitEnd();
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "layers", "(L" + GUI_LAYER + ";)L" + GUI_LAYER + ";", null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitInsn(ACONST_NULL);
        mv.visitInsn(ACONST_NULL);
        mv.visitMethodInsn(INVOKEINTERFACE, GUI_LAYER, "render", OLD_RENDER, true);
        Handle metafactory = new Handle(H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory",
                "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodType;"
                        + "Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/CallSite;", false);
        mv.visitInvokeDynamicInsn("render", "()L" + GUI_LAYER + ";", metafactory, Type.getMethodType(OLD_RENDER),
                new Handle(H_INVOKESTATIC, "mod/Layers", "lambda$draw$0", OLD_RENDER, false), Type.getMethodType(OLD_RENDER));
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name, String desc) {
        return node.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(desc)).findFirst().orElse(null);
    }

    private static List<String> calls(MethodNode method) {
        List<String> found = new ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call) {
                found.add(call.owner + "." + call.name + (call.owner.equals("mod/Hud") ? call.desc : ""));
            }
        }
        return found;
    }
}
