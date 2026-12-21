/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.retromod.loaderapi.CliHarness;
import com.retromod.util.McReflect;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** A moved mixin hook survives the whole Fabric runtime and CLI paths into the jar they write, for a 26.3 and a 1.20.1 mod. */
class MixinRelocationsPathTest {

    private static final Path WORK = Path.of(System.getProperty("user.home"), "Development/Minecraft/RetroMod/.retromod-work");
    private static final Path CLIENT_264 = WORK.resolve("issuetest/v264/h264fab/client-26.4.jar");
    private static final String BALL = "net/minecraft/world/entity/projectile/throwableitemprojectile/ThrowableBallProjectile";
    private static final String SNOWBALL = "net/minecraft/world/entity/projectile/throwableitemprojectile/Snowball";

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;
    private Field indexField;
    private FuzzyMethodResolver savedIndex;

    @TempDir
    Path dir;

    @BeforeEach
    void index264Host() throws Exception {
        assumeTrue(Files.isRegularFile(CLIENT_264), "the 26.4 client jar is local test material");
        // The shared transformer indexes its host once, so the 26.4 index is put in place for these runs and taken out after.
        FuzzyMethodResolver index = new FuzzyMethodResolver();
        index.indexJar(CLIENT_264);
        indexField = RetromodTransformer.class.getDeclaredField("fuzzyResolver");
        indexField.setAccessible(true);
        savedIndex = (FuzzyMethodResolver) indexField.get(transformer);
        indexField.set(transformer, index);
        McReflect.setForceForge(false);
        McReflect.setForceNeoForge(false);
        ModVersionDetector.setDefaultPreferredLoader(null);
    }

    @AfterEach
    void restore() throws Exception {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        transformer.setModSourceVersion(null);
        transformer.clearLinkedLibraries();
        transformer.clearRedirectsForTesting();
        if (indexField != null) indexField.set(transformer, savedIndex);
    }

    @Test
    @DisplayName("Fabric runtime: Snow! Real Magic's snowball hook and its config entry survive the repackaged jar")
    void fabricRuntimeKeepsTheMovedHook() throws Exception {
        Path source = WORK.resolve("survey/dl-fabric263x/SnowRealMagic-mc26.3-Fabric-26.3.5.jar");
        assumeTrue(Files.isRegularFile(source), "local test material");
        Path input = Files.copy(source, Files.createDirectories(dir.resolve("in")).resolve(source.getFileName()));
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        transformer.clearRedirectsForTesting();
        RetromodPreLaunch.registerShimsForTransform("26.4");
        Path output = new FabricModTransformer("26.4").transformMod(input, Files.createDirectories(dir.resolve("out")));
        assertNotNull(output, "the Fabric runtime writes a jar");

        try (JarFile jar = new JarFile(output.toFile())) {
            ClassNode moved = read(jar, "snownee/snow/mixin/SnowballMixinRetromodMoved");
            assertNotNull(moved, "the new mixin is in the repackaged jar");
            assertEquals(BALL, target(moved));
            assertGuard(method(moved, "srm_addSnowToLeaves"), SNOWBALL);
            assertNull(method(read(jar, "snownee/snow/mixin/SnowballMixin"), "srm_addSnowToLeaves"), "the old mixin gave up the hook");
            // The runtime rewrites the config again after the pass; the new entry and the mod's plugin are still there.
            JsonObject config = json(jar, "snowrealmagic.mixins.json");
            assertTrue(config.getAsJsonArray("mixins").toString().contains("\"SnowballMixinRetromodMoved\""), config.toString());
            assertEquals("snownee.snow.mixin.MixinPlugin", config.get("plugin").getAsString());
        }
    }

    @Test
    @DisplayName("CLI: Trinkets for 1.20.1 goes through the whole intermediary chain, and its inventory screen hook moves up")
    void olderIntermediaryModThroughTheCli() throws Exception {
        Path source = WORK.resolve("survey/dl-fabric1201/trinkets-3.7.2.jar");
        assumeTrue(Files.isRegularFile(source), "local test material");
        Path input = Files.copy(source, Files.createDirectories(dir.resolve("in")).resolve(source.getFileName()));
        Path output = Files.createDirectories(dir.resolve("out")).resolve("trinkets.jar");
        CliHarness.transform(input, output, "26.4");

        try (JarFile jar = new JarFile(output.toFile())) {
            ClassNode moved = read(jar, "dev/emi/trinkets/mixin/InventoryScreenMixinRetromodMoved");
            assertNotNull(moved, "the init hook moved out of the inventory screen mixin");
            assertEquals("net/minecraft/client/gui/screens/inventory/AbstractRecipeBookScreen", target(moved));
            MethodNode hook = method(moved, "init");
            // The selector the mod wrote as a development name, read through its remapped refmap, now names the host's method.
            assertEquals(List.of("init()V"), value(annotation(hook, "Lorg/spongepowered/asm/mixin/injection/Inject;"), "method"));
            assertGuard(hook, "net/minecraft/client/gui/screens/inventory/InventoryScreen");
            assertTrue(json(jar, "trinkets.mixins.json").getAsJsonArray("client").toString().contains("\"InventoryScreenMixinRetromodMoved\""));
        }
    }

    // ---- reading the output ----

    private static void assertGuard(MethodNode hook, String old) {
        assertNotNull(hook);
        List<AbstractInsnNode> code = new ArrayList<>();
        for (AbstractInsnNode insn : hook.instructions) if (insn.getOpcode() >= 0) code.add(insn);
        assertEquals(Opcodes.ALOAD, code.get(0).getOpcode());
        assertTrue(code.get(1) instanceof TypeInsnNode type && type.getOpcode() == Opcodes.INSTANCEOF && type.desc.equals(old),
                "the hook first checks the instance is " + old);
    }

    private static ClassNode read(JarFile jar, String name) throws Exception {
        var entry = jar.getJarEntry(name + ".class");
        if (entry == null) return null;
        ClassNode node = new ClassNode();
        try (var in = jar.getInputStream(entry)) {
            new ClassReader(in).accept(node, 0);
        }
        return node;
    }

    private static JsonObject json(JarFile jar, String name) throws Exception {
        try (var in = jar.getInputStream(jar.getJarEntry(name))) {
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static String target(ClassNode mixin) {
        for (List<AnnotationNode> list : java.util.Arrays.asList(mixin.visibleAnnotations, mixin.invisibleAnnotations)) {
            if (list == null) continue;
            for (AnnotationNode annotation : list) {
                if (annotation.desc.equals("Lorg/spongepowered/asm/mixin/Mixin;") && value(annotation, "value") instanceof List<?> types) {
                    return ((Type) types.get(0)).getInternalName();
                }
            }
        }
        return null;
    }

    private static MethodNode method(ClassNode node, String name) {
        if (node == null) return null;
        for (MethodNode method : node.methods) if (method.name.equals(name)) return method;
        return null;
    }

    private static AnnotationNode annotation(MethodNode method, String desc) {
        for (List<AnnotationNode> list : java.util.Arrays.asList(method.visibleAnnotations, method.invisibleAnnotations)) {
            if (list == null) continue;
            for (AnnotationNode annotation : list) if (annotation.desc.equals(desc)) return annotation;
        }
        return null;
    }

    private static Object value(AnnotationNode annotation, String key) {
        for (int i = 0; annotation.values != null && i + 1 < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i))) return annotation.values.get(i + 1);
        }
        return null;
    }
}
