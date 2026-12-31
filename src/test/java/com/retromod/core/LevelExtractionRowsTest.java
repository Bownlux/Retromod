/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import com.retromod.loaderapi.CliHarness;
import com.retromod.loaderapi.LoaderApiContext;
import com.retromod.loaderapi.LoaderApiFixtures;
import com.retromod.loaderapi.LoaderApiRuntime;
import com.retromod.loaderapi.LoaderApiTestSupport;
import com.retromod.loaderapi.fabric.v26.FabricApiLinkCheck;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.jar.JarFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Batch H2: a mod built for 26.1 keeps its extraction callbacks on 26.2 and newer, where Fabric API moved them to LevelExtractionEvents. */
class LevelExtractionRowsTest {

    private static final String LEVEL = "net/fabricmc/fabric/api/client/rendering/v1/level/";
    private static final String OLD = LEVEL + "LevelRenderEvents$";
    private static final String NEW = LEVEL + "LevelExtractionEvents$";
    private static final String EVENT = "net/fabricmc/fabric/api/event/Event";
    private static final String CONTEXT = "L" + LEVEL + "LevelExtractionContext;";
    private static final String REGISTER = "fixture/h2/ClientEvents";
    private static final String LISTENER = "fixture/h2/OutlineListener";

    /** {field LevelRenderEvents kept, callback, method, descriptor}: the two callbacks 26.2 moved. */
    private static final String[][] CALLBACKS = {
        {"END_EXTRACTION", "EndExtraction", "endExtraction", "(" + CONTEXT + ")V"},
        {"AFTER_BLOCK_OUTLINE_EXTRACTION", "AfterBlockOutlineExtraction", "afterBlockOutlineExtraction",
            "(" + CONTEXT + "Lnet/minecraft/world/phys/HitResult;)V"},
    };

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private AutoCloseable runtime;
    private String savedHost;

    @TempDir
    Path dir;

    @BeforeEach
    void setUp() {
        savedHost = RetromodVersion.TARGET_MC_VERSION;
        transformer.clearRedirectsForTesting();
        runtime = LoaderApiTestSupport.runtimeOn(LoaderApiTestSupport.fabricProvider());
    }

    @AfterEach
    void tearDown() throws Exception {
        runtime.close();
        transformer.setModSourceVersion(null);
        transformer.clearRedirectsForTesting();
        RetromodVersion.TARGET_MC_VERSION = savedHost;
    }

    @Test
    @DisplayName("On 26.2 to 26.4.1 the CLI points a 26.1 mod's lambdas and class references at LevelExtractionEvents")
    void cliMovesBothCallbacksFrom262() throws Exception {
        Path input = modJar();
        for (String host : List.of("26.2", "26.3", "26.4", "26.4.1")) {
            transformer.clearRedirectsForTesting();
            Path output = dir.resolve("cli-" + host + ".jar");
            CliHarness.transform(input, output, host);
            assertMoved(classes(output), host + " CLI");
            // The runtime's own report names no Fabric API reference the host lacks, so it stops naming the old callbacks.
            assertEquals(0, FabricApiLinkCheck.reportJar(Files.readAllBytes(output), "fixture", host), host);
        }
    }

    @Test
    @DisplayName("On 26.4.1 the Fabric runtime path and AOT move the callbacks as the CLI does")
    void runtimeAndAotPathsMoveThem() throws Exception {
        String host = "26.4.1";
        Path input = modJar();
        RetromodVersion.TARGET_MC_VERSION = host;
        RetromodPreLaunch.registerShimsForTransform(host);
        Path runtimeOut = new FabricModTransformer(host).transformMod(input,
                Files.createDirectory(dir.resolve("mods")));
        assertMoved(classes(runtimeOut), "runtime path");

        transformer.clearRedirectsForTesting();
        Path aotOut = dir.resolve("aot.jar");
        CliHarness.aot(input, aotOut, host);
        assertMoved(classes(aotOut), "AOT");
    }

    @Test
    @DisplayName("On 26.1, where Fabric API still has both callbacks on LevelRenderEvents, nothing changes")
    void nothingChangesOn261() {
        RetromodVersion.TARGET_MC_VERSION = "26.1";
        LoaderApiRuntime.prepare(transformer, new LoaderApiContext("fabric", "26.1",
                LoaderApiContext.TransformPath.TEST, null));
        transformer.setModSourceVersion("26.1");
        for (String[] callback : CALLBACKS) {
            assertNull(transformer.getClassRedirects().get(OLD + callback[1]), callback[1]);
        }
        Map<String, byte[]> out = new LinkedHashMap<>();
        for (Map.Entry<String, byte[]> fixture : fixtures().entrySet()) {
            byte[] transformed = transformer.transformClass(fixture.getValue(), fixture.getKey());
            out.put(fixture.getKey(), transformed != null ? transformed : fixture.getValue());
        }
        Set<String> names = referencedNames(out);
        for (String[] callback : CALLBACKS) {
            assertTrue(names.contains(OLD + callback[1]), callback[1] + " keeps its 26.1 name: " + names);
            assertFalse(names.contains(NEW + callback[1]), callback[1] + " is not moved on 26.1");
        }
    }

    // ---- Checks ---------------------------------------------------------------------------------

    /** Each lambda, implements list, cast and field type names the moved callback; the field reads stay on LevelRenderEvents. */
    private static void assertMoved(Map<String, byte[]> classes, String path) {
        Set<String> names = referencedNames(classes);
        for (String[] callback : CALLBACKS) {
            assertFalse(names.contains(OLD + callback[1]), path + ": still names " + callback[1] + ": " + names);
        }
        ClassNode register = node(classes.get(REGISTER));
        List<String> lambdas = new ArrayList<>();
        List<String> fields = new ArrayList<>();
        for (MethodNode method : register.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof InvokeDynamicInsnNode indy) lambdas.add(indy.name + indy.desc);
                if (insn instanceof FieldInsnNode field) fields.add(field.owner + "." + field.name);
            }
        }
        assertEquals(List.of("endExtraction()L" + NEW + "EndExtraction;",
                "afterBlockOutlineExtraction()L" + NEW + "AfterBlockOutlineExtraction;"), lambdas, path);
        assertEquals(List.of(LEVEL + "LevelRenderEvents.END_EXTRACTION",
                LEVEL + "LevelRenderEvents.AFTER_BLOCK_OUTLINE_EXTRACTION"), fields, path);

        ClassNode listener = node(classes.get(LISTENER));
        assertEquals(List.of(NEW + "AfterBlockOutlineExtraction"), listener.interfaces, path);
        assertEquals("L" + NEW + "EndExtraction;", listener.fields.get(0).desc, path);
        List<String> casts = new ArrayList<>();
        for (MethodNode method : listener.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof TypeInsnNode cast && cast.getOpcode() == Opcodes.CHECKCAST) casts.add(cast.desc);
            }
        }
        assertEquals(List.of(NEW + "EndExtraction"), casts, path);
    }

    /** Every internal name the classes reference, in any position, collected through a remapper that changes nothing. */
    private static Set<String> referencedNames(Map<String, byte[]> classes) {
        Set<String> names = new TreeSet<>();
        Remapper recorder = new Remapper() {
            @Override
            public String map(String internalName) {
                names.add(internalName);
                return internalName;
            }
        };
        for (byte[] bytes : classes.values()) {
            new ClassReader(bytes).accept(new ClassRemapper(new ClassWriter(0), recorder), 0);
        }
        return names;
    }

    private static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    // ---- The 26.1 mod ---------------------------------------------------------------------------

    /** The fixtures as a jar built for 26.1.2 with Fabric API 0.154, as Architectury 20.2.21 is. */
    private Path modJar() throws Exception {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\n\r\n".getBytes(StandardCharsets.UTF_8));
        entries.put("fabric.mod.json", ("{\"schemaVersion\":1,\"id\":\"h2fixture\",\"version\":\"1.0\","
                + "\"environment\":\"client\",\"depends\":{\"minecraft\":\">=26.1.2\",\"fabric-api\":\">=0.154.0\"}}")
                .getBytes(StandardCharsets.UTF_8));
        fixtures().forEach((name, bytes) -> entries.put(name + ".class", bytes));
        Path jar = dir.resolve("h2fixture.jar");
        Files.write(jar, LoaderApiFixtures.jar(entries));
        return jar;
    }

    private static Map<String, byte[]> fixtures() {
        Map<String, byte[]> fixtures = new LinkedHashMap<>();
        fixtures.put(REGISTER, registerClass());
        fixtures.put(LISTENER, listenerClass());
        return fixtures;
    }

    /** Registers a lambda for each callback on the field LevelRenderEvents keeps, as Architectury's client setup does. */
    private static byte[] registerClass() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, REGISTER, null, "java/lang/Object", null);
        // javac records each nested callback type the class names.
        for (String[] callback : CALLBACKS) {
            cw.visitInnerClass(OLD + callback[1], LEVEL + "LevelRenderEvents", callback[1],
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE);
        }
        MethodVisitor mv = LoaderApiFixtures.method(cw, "register", "()V");
        for (String[] callback : CALLBACKS) {
            mv.visitFieldInsn(Opcodes.GETSTATIC, LEVEL + "LevelRenderEvents", callback[0], "L" + EVENT + ";");
            LoaderApiFixtures.lambda(mv, OLD + callback[1], callback[2], callback[3], REGISTER, callback[2] + "Body");
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, EVENT, "register", "(Ljava/lang/Object;)V", false);
        }
        LoaderApiFixtures.end(mv, Opcodes.RETURN);
        for (String[] callback : CALLBACKS) LoaderApiFixtures.lambdaBody(cw, callback[2] + "Body", callback[3]);
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** Implements the old outline callback, keeps an old end callback in a field and casts to it. */
    private static byte[] listenerClass() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, LISTENER, null, "java/lang/Object",
                new String[]{OLD + "AfterBlockOutlineExtraction"});
        cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "end", "L" + OLD + "EndExtraction;", null, null).visitEnd();
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        LoaderApiFixtures.end(init, Opcodes.RETURN);
        MethodVisitor outline = cw.visitMethod(Opcodes.ACC_PUBLIC, CALLBACKS[1][2], CALLBACKS[1][3], null, null);
        outline.visitCode();
        LoaderApiFixtures.end(outline, Opcodes.RETURN);
        MethodVisitor keep = LoaderApiFixtures.method(cw, "keep", "(Ljava/lang/Object;)V");
        keep.visitVarInsn(Opcodes.ALOAD, 0);
        keep.visitTypeInsn(Opcodes.CHECKCAST, OLD + "EndExtraction");
        keep.visitFieldInsn(Opcodes.PUTSTATIC, LISTENER, "end", "L" + OLD + "EndExtraction;");
        LoaderApiFixtures.end(keep, Opcodes.RETURN);
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** The translated jar's own classes, by internal name. */
    private static Map<String, byte[]> classes(Path jar) throws Exception {
        Map<String, byte[]> classes = new LinkedHashMap<>();
        try (JarFile file = new JarFile(jar.toFile())) {
            for (var it = file.entries(); it.hasMoreElements(); ) {
                var entry = it.nextElement();
                if (!entry.getName().startsWith("fixture/") || !entry.getName().endsWith(".class")) continue;
                classes.put(entry.getName().substring(0, entry.getName().length() - 6),
                        file.getInputStream(entry).readAllBytes());
            }
        }
        assertEquals(Set.of(REGISTER, LISTENER), classes.keySet(), jar.getFileName().toString());
        return classes;
    }
}
