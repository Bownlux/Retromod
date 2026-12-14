/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.loaderapi.CliHarness;
import com.retromod.loaderapi.LoaderApiFixtures;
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
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.jar.JarFile;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** The buffer stand-ins take each host's own topology and vertex format classes, so they link on 26.2, 26.3 and 26.4. */
class RenderBufferHostShapesTest {

    private static final String RENDER_TYPE = "net/minecraft/client/renderer/rendertype/RenderType";
    private static final String BLAZE_TOPOLOGY = "com/mojang/blaze3d/PrimitiveTopology";
    private static final String BLAZE_FORMAT = "com/mojang/blaze3d/vertex/VertexFormat";
    private static final String PEARL_TOPOLOGY = "com/mojang/renderpearl/api/pipeline/PrimitiveTopology";
    private static final String PEARL_FORMAT = "com/mojang/renderpearl/api/vertex/VertexFormat";
    private static final List<String> ALL_TYPES = List.of(BLAZE_TOPOLOGY, BLAZE_FORMAT, PEARL_TOPOLOGY, PEARL_FORMAT);
    private static final Path WORK = Path.of(System.getProperty("user.home"), "Development/Minecraft/RetroMod/.retromod-work");
    private static final Map<String, Path> CLIENTS = Map.of(
            "26.2", Path.of(System.getProperty("user.home"),
                    "Library/Application Support/PrismLauncher/libraries/com/mojang/minecraft/26.2/minecraft-26.2-client.jar"),
            "26.3", WORK.resolve("issuetest/v264/h263fab/client-26.3.jar"),
            "26.4", WORK.resolve("issuetest/v264/h264fab/client-26.4.jar"));

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @TempDir
    Path dir;

    @AfterEach
    void reset() {
        RetromodTransformer.getInstance().clearRedirectsForTesting();
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
    }

    @Test
    @DisplayName("The host's RenderType names its pair; with no client to read, the target does")
    void theHostOrTheTargetPicksTheTypes() {
        assertEquals(new RenderBufferSynthetics.BufferTypes(PEARL_TOPOLOGY, BLAZE_FORMAT),
                RenderBufferSynthetics.hostTypes(renderType(PEARL_TOPOLOGY, BLAZE_FORMAT), "26.3"), "a read host wins");
        assertEquals(RenderBufferSynthetics.BufferTypes.MC_26_2, RenderBufferSynthetics.hostTypes(null, "26.2"));
        assertEquals(RenderBufferSynthetics.BufferTypes.MC_26_3, RenderBufferSynthetics.hostTypes(null, "26.3.1"));
        assertEquals(RenderBufferSynthetics.BufferTypes.MC_26_4, RenderBufferSynthetics.hostTypes(null, "26.4"));
        assertEquals(RenderBufferSynthetics.BufferTypes.MC_26_4, RenderBufferSynthetics.hostTypes(null, "26.5"));
        assertEquals(RenderBufferSynthetics.BufferTypes.MC_26_3,
                RenderBufferSynthetics.hostTypes(renderType(null, null), "26.3"), "a RenderType without the two falls back");
    }

    @Test
    @DisplayName("Each stand-in names only its host's pair")
    void eachShapeNamesOnlyItsPair() {
        for (RenderBufferSynthetics.BufferTypes types : List.of(RenderBufferSynthetics.BufferTypes.MC_26_2,
                RenderBufferSynthetics.BufferTypes.MC_26_3, RenderBufferSynthetics.BufferTypes.MC_26_4)) {
            TreeSet<String> named = new TreeSet<>();
            named.addAll(typesNamed(RenderBufferSynthetics.generateBufferSource(types)));
            named.addAll(typesNamed(RenderBufferSynthetics.generateTesselator(types)));
            named.retainAll(ALL_TYPES);
            assertEquals(new TreeSet<>(List.of(types.topology(), types.format())), named, types.toString());
        }
    }

    @Test
    @DisplayName("Registered for 26.3 or 26.4 without a client to read, the stand-ins take that target's pair")
    void registrationFollowsTheTarget() {
        for (String target : List.of("26.2", "26.3", "26.4")) {
            RetromodTransformer t = RetromodTransformer.getInstance();
            t.clearRedirectsForTesting();
            RetromodVersion.TARGET_MC_VERSION = target;
            RenderBufferSynthetics.register(t);
            TreeSet<String> named = new TreeSet<>(typesNamed(t.getSyntheticClasses().get(RenderBufferSynthetics.BS)));
            named.addAll(typesNamed(t.getSyntheticClasses().get(RenderBufferSynthetics.TES)));
            named.retainAll(ALL_TYPES);
            RenderBufferSynthetics.BufferTypes expected = RenderBufferSynthetics.hostTypes(null, target);
            assertEquals(new TreeSet<>(List.of(expected.topology(), expected.format())), named, target);
        }
    }

    @Test
    @DisplayName("Every member the stand-ins name exists in the real 26.2, 26.3 and 26.4 clients")
    void theStandInsLinkOnEachRealClient() throws Exception {
        int checked = 0;
        for (Map.Entry<String, Path> client : CLIENTS.entrySet()) {
            if (!Files.isRegularFile(client.getValue())) continue;
            try (ZipFile jar = new ZipFile(client.getValue().toFile())) {
                RenderBufferSynthetics.BufferTypes types =
                        RenderBufferSynthetics.hostTypes(read(jar, RENDER_TYPE), client.getKey());
                List<String> missing = new ArrayList<>();
                missing.addAll(missingMembers(jar, RenderBufferSynthetics.generateBufferSource(types)));
                missing.addAll(missingMembers(jar, RenderBufferSynthetics.generateTesselator(types)));
                assertEquals(List.of(), missing, client.getKey() + " lacks what its stand-ins name");
                checked++;
            }
        }
        assumeTrue(checked > 0, "no 26.2, 26.3 or 26.4 client jar on this machine");
    }

    @Test
    @DisplayName("A 26.3 Fabric mod translated for 26.4 embeds the buffer stand-in in 26.4's types")
    void a263ModOn264EmbedsTheStandInIn264Types() throws Exception {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("fabric.mod.json", ("{\"schemaVersion\":1,\"id\":\"buffers263\",\"version\":\"1.0\","
                + "\"depends\":{\"minecraft\":\"~26.3\"}}").getBytes(StandardCharsets.UTF_8));
        entries.put("fixture/buffers263/LevelOverlay.class", levelOverlay());
        Path input = dir.resolve("buffers263.jar");
        Files.write(input, LoaderApiFixtures.jar(entries));
        Path output = dir.resolve("buffers263-26.4.jar");
        CliHarness.transform(input, output, "26.4");

        try (JarFile jar = new JarFile(output.toFile())) {
            String embedded = jar.stream().map(entry -> entry.getName())
                    .filter(name -> name.endsWith("shim/common/embedded/MultiBufferSourceImpl.class")).findFirst().orElse(null);
            assertNotNull(embedded, "the old buffer source call embeds the stand-in");
            TreeSet<String> named = new TreeSet<>(typesNamed(jar.getInputStream(jar.getEntry(embedded)).readAllBytes()));
            named.retainAll(ALL_TYPES);
            assertEquals(new TreeSet<>(List.of(PEARL_TOPOLOGY, BLAZE_FORMAT)), named,
                    "26.4 builds with renderpearl's topology and blaze3d's vertex format");
        }
    }

    // ---- helpers ----

    // A RenderType with the two accessors returning the given classes, or neither when both are null.
    private static ClassNode renderType(String topology, String format) {
        ClassNode node = new ClassNode();
        node.name = RENDER_TYPE;
        node.methods = new ArrayList<>();
        if (topology != null) node.methods.add(new MethodNode(Opcodes.ACC_PUBLIC, "primitiveTopology", "()L" + topology + ";", null, null));
        if (format != null) node.methods.add(new MethodNode(Opcodes.ACC_PUBLIC, "format", "()L" + format + ";", null, null));
        return node;
    }

    // A 26.3-era level renderer that asks Fabric's level render context for its buffer source.
    private static byte[] levelOverlay() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "fixture/buffers263/LevelOverlay", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "buffers",
                "(Lnet/fabricmc/fabric/api/client/rendering/v1/level/LevelRenderContext;)Ljava/lang/Object;", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, RenderBufferSynthetics.LEVEL_CONTEXT, "consumers",
                "()Lnet/minecraft/client/renderer/MultiBufferSource;", true);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    // Every class a class file names in its descriptors and instructions.
    private static List<String> typesNamed(byte[] bytes) {
        List<String> names = new ArrayList<>();
        ClassNode node = node(bytes);
        for (FieldNode field : node.fields) addTypes(names, Type.getType(field.desc));
        for (MethodNode method : node.methods) {
            addTypes(names, Type.getMethodType(method.desc));
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call) {
                    names.add(call.owner);
                    addTypes(names, Type.getMethodType(call.desc));
                } else if (insn instanceof FieldInsnNode access) {
                    names.add(access.owner);
                    addTypes(names, Type.getType(access.desc));
                }
            }
        }
        return names;
    }

    private static void addTypes(List<String> names, Type type) {
        if (type.getSort() == Type.METHOD) {
            for (Type argument : type.getArgumentTypes()) addTypes(names, argument);
            addTypes(names, type.getReturnType());
        } else if (type.getSort() == Type.OBJECT) {
            names.add(type.getInternalName());
        }
    }

    // The game members a stand-in calls or reads that the client jar lacks, looked up through supertypes.
    private static List<String> missingMembers(ZipFile jar, byte[] standIn) throws Exception {
        List<String> missing = new ArrayList<>();
        for (MethodNode method : node(standIn).methods) {
            for (AbstractInsnNode insn : method.instructions) {
                String owner;
                String member;
                if (insn instanceof MethodInsnNode call) {
                    owner = call.owner;
                    member = call.name + call.desc;
                } else if (insn instanceof FieldInsnNode access) {
                    owner = access.owner;
                    member = access.name + ":" + access.desc;
                } else {
                    continue;
                }
                if (!owner.startsWith("net/minecraft/") && !owner.startsWith("com/mojang/")) continue;
                if (!declares(jar, owner, member)) missing.add(owner + "." + member);
            }
        }
        return missing;
    }

    private static boolean declares(ZipFile jar, String owner, String member) throws Exception {
        List<String> pending = new ArrayList<>(List.of(owner));
        while (!pending.isEmpty()) {
            ClassNode node = read(jar, pending.remove(0));
            if (node == null) continue;
            for (MethodNode method : node.methods) {
                if (member.equals(method.name + method.desc)) return true;
            }
            for (FieldNode field : node.fields) {
                if (member.equals(field.name + ":" + field.desc)) return true;
            }
            if (node.superName != null) pending.add(node.superName);
            pending.addAll(node.interfaces);
        }
        return false;
    }

    private static ClassNode read(ZipFile jar, String name) throws Exception {
        var entry = jar.getEntry(name + ".class");
        if (entry == null) return null;
        ClassNode node = new ClassNode();
        new ClassReader(jar.getInputStream(entry).readAllBytes()).accept(node, ClassReader.SKIP_CODE);
        return node;
    }

    private static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }
}
