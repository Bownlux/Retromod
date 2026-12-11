/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.loaderapi.CliHarness;
import com.retromod.loaderapi.LoaderApiFixtures;
import com.retromod.loaderapi.LoaderApiTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Batch D7: renderer and fluid calls of mods built for 26.3 that 26.4 removed reach Retromod's helpers on 26.4 only. */
class Renderer264RowsTest {

    private static final String MOD = "fixture/d7/RendererCalls";
    private static final String FLUIDS = "com/retromod/legacyapi/fabric/client/render/fluid/LegacyFluidRenderingRegistry264";
    private static final String CALLS = "com/retromod/legacyapi/fabric/client/renderer/LegacyRenderer264Calls";
    private static final String REGISTRY = "net/fabricmc/fabric/api/client/render/fluid/v1/FluidRenderingRegistry";
    private static final String FLUID = "Lnet/minecraft/world/level/material/Fluid;";
    private static final String UNBAKED = "Lnet/minecraft/client/renderer/block/FluidModel$Unbaked;";
    private static final String HANDLER = "Lnet/fabricmc/fabric/api/client/render/fluid/v1/FluidRenderHandler;";
    private static final String PAIR = "(" + FLUID + FLUID + UNBAKED + ")V";
    private static final String PAIR_WITH_HANDLER = "(" + FLUID + FLUID + UNBAKED + HANDLER + ")V";
    private static final String MESH = "net/fabricmc/fabric/api/client/renderer/v1/mesh/";
    private static final String BUFFER = "(ILcom/mojang/blaze3d/vertex/VertexConsumer;)V";
    private static final String SUBMIT = "(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/item/ItemDisplayContext;III[I"
            + "Lnet/minecraft/client/resources/model/geometry/ItemQuads;L" + MESH + "MeshView;"
            + "Lnet/minecraft/client/renderer/item/ItemStackRenderState$FoilType;)V";
    private static final String COLLECTOR = "net/fabricmc/fabric/api/client/renderer/v1/render/FabricOrderedSubmitNodeCollector";

    private AutoCloseable runtime;
    private final String savedHost = RetromodVersion.TARGET_MC_VERSION;

    @TempDir
    Path dir;

    @AfterEach
    void tearDown() throws Exception {
        if (runtime != null) runtime.close();
        RetromodTransformer.getInstance().clearRedirectsForTesting();
        RetromodVersion.TARGET_MC_VERSION = savedHost;
    }

    @Test
    @DisplayName("On 26.4 a 26.3 mod's pair registrations, quad buffer call and mesh view submit reach the helpers, which travel with it")
    void callsReachTheHelpersOn264() throws Exception {
        Map<String, byte[]> classes = translate("26.4");
        assertEquals(List.of(
                "INVOKESTATIC " + FLUIDS + ".register" + PAIR,
                "INVOKESTATIC " + FLUIDS + ".register" + PAIR_WITH_HANDLER,
                "INVOKESTATIC " + CALLS + ".buffer(L" + MESH + "QuadView;" + BUFFER.substring(1),
                "INVOKESTATIC " + CALLS + ".submitItem(L" + COLLECTOR + ";" + SUBMIT.substring(1),
                "INVOKESTATIC " + CALLS + ".submitItem(L" + COLLECTOR + ";" + SUBMIT.substring(1)), calls(classes.get(MOD)));
        assertTrue(classes.containsKey(FLUIDS) && classes.containsKey(CALLS), "the helpers are copied into the mod: " + classes.keySet());
    }

    @Test
    @DisplayName("On 26.3 the same mod keeps its own calls, which its host still has")
    void hostsBefore264KeepTheCalls() throws Exception {
        List<String> calls = calls(translate("26.3").get(MOD));
        assertEquals(List.of("INVOKESTATIC " + REGISTRY + ".register" + PAIR, "INVOKESTATIC " + REGISTRY + ".register" + PAIR_WITH_HANDLER,
                "INVOKEINTERFACE " + MESH + "QuadEmitter.buffer" + BUFFER, "INVOKEINTERFACE " + COLLECTOR + ".submitItem" + SUBMIT,
                "INVOKEINTERFACE net/minecraft/client/renderer/SubmitNodeCollector.submitItem" + SUBMIT), calls);
    }

    private Map<String, byte[]> translate(String host) throws Exception {
        if (runtime == null) runtime = LoaderApiTestSupport.runtimeOn(LoaderApiTestSupport.fabricProvider());
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\n\r\n".getBytes(StandardCharsets.UTF_8));
        entries.put("fabric.mod.json", ("{\"schemaVersion\":1,\"id\":\"d7mod\",\"version\":\"1.0\",\"environment\":\"client\","
                + "\"depends\":{\"minecraft\":\"26.3\",\"fabric-api\":\"*\"}}").getBytes(StandardCharsets.UTF_8));
        entries.put(MOD + ".class", rendererCalls());
        Path input = dir.resolve("d7mod-" + host + "-in.jar");
        Files.write(input, LoaderApiFixtures.jar(entries));
        Path output = dir.resolve("d7mod-" + host + ".jar");
        CliHarness.transform(input, output, host);
        Map<String, byte[]> translated = new HashMap<>();
        try (JarFile file = new JarFile(output.toFile())) {
            for (var it = file.entries(); it.hasMoreElements(); ) {
                var entry = it.nextElement();
                if (!entry.getName().endsWith(".class")) continue;
                String name = entry.getName().substring(0, entry.getName().length() - 6);
                // Synthetics are copied under a per-mod package; the helper keeps its own name at the end.
                int helper = name.indexOf("com/retromod/legacyapi/");
                translated.put(helper > 0 ? name.substring(helper) : name, file.getInputStream(entry).readAllBytes());
            }
        }
        return translated;
    }

    // One method per call, as a mod built for 26.3 compiles it.
    private static byte[] rendererCalls() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, MOD, null, "java/lang/Object", null);
        call(cw, "pair", PAIR, Opcodes.INVOKESTATIC, REGISTRY, "register", PAIR, false);
        call(cw, "pairWithHandler", PAIR_WITH_HANDLER, Opcodes.INVOKESTATIC, REGISTRY, "register", PAIR_WITH_HANDLER, false);
        call(cw, "buffer", "(L" + MESH + "QuadEmitter;" + BUFFER.substring(1), Opcodes.INVOKEINTERFACE, MESH + "QuadEmitter", "buffer",
                BUFFER, true);
        call(cw, "submitFabric", "(L" + COLLECTOR + ";" + SUBMIT.substring(1), Opcodes.INVOKEINTERFACE, COLLECTOR, "submitItem", SUBMIT,
                true);
        // Fabric API injects its collector interface into the vanilla one, so a 26.3 mod calls it on the vanilla type.
        call(cw, "submitVanilla", "(Lnet/minecraft/client/renderer/SubmitNodeCollector;" + SUBMIT.substring(1), Opcodes.INVOKEINTERFACE,
                "net/minecraft/client/renderer/SubmitNodeCollector", "submitItem", SUBMIT, true);
        cw.visitEnd();
        return cw.toByteArray();
    }

    // A static method that passes its arguments straight to the call.
    private static void call(ClassWriter cw, String name, String desc, int opcode, String owner, String target, String targetDesc,
            boolean itf) {
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, name, desc, null, null);
        mv.visitCode();
        int slot = 0;
        for (Type argument : Type.getArgumentTypes(desc)) {
            mv.visitVarInsn(argument.getOpcode(Opcodes.ILOAD), slot);
            slot += argument.getSize();
        }
        mv.visitMethodInsn(opcode, owner, target, targetDesc, itf);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static List<String> calls(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        List<String> calls = new ArrayList<>();
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call && !call.owner.startsWith("java/")) {
                    calls.add((call.getOpcode() == Opcodes.INVOKESTATIC ? "INVOKESTATIC " : "INVOKEINTERFACE ")
                            + call.owner.substring(Math.max(0, call.owner.indexOf("com/retromod/legacyapi/")))
                            + "." + call.name + call.desc);
                }
            }
        }
        return calls;
    }
}
