/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import com.retromod.cli.RetromodCli;
import com.retromod.embedder.ModVersionInfo;
import com.retromod.shim.forge.Forge_1_20_to_NeoForge_1_21;
import com.retromod.util.McReflect;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarInputStream;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A jar built for Forge and NeoForge keeps its Forge branch inert when it is translated for NeoForge. */
class ForgeBranchGuardTest {

    private static final String FORGE_MOD = "Lnet/minecraftforge/fml/common/Mod;";
    private static final String NEOFORGE_MOD = "Lnet/neoforged/fml/common/Mod;";
    private static final String FORGE_SUBSCRIBER = "Lnet/minecraftforge/fml/common/Mod$EventBusSubscriber;";
    private static final String NEOFORGE_SUBSCRIBER = "Lnet/neoforged/fml/common/EventBusSubscriber;";
    private static final String HOST = "26.4";

    @TempDir
    Path dir;

    private Field cliTarget;
    private String savedCliTarget;
    private String savedTarget;

    @BeforeEach
    void neoForgeHost() throws Exception {
        cliTarget = RetromodCli.class.getDeclaredField("TARGET_MC_VERSION");
        cliTarget.setAccessible(true);
        savedCliTarget = (String) cliTarget.get(null);
        savedTarget = RetromodVersion.TARGET_MC_VERSION;
        // A NeoForge host with the Forge to NeoForge shim, which redirects @Mod and @Mod.EventBusSubscriber.
        McReflect.setForceNeoForge(true);
        RetromodVersion.TARGET_MC_VERSION = HOST;
        cliTarget.set(null, HOST);
        RetromodTransformer transformer = RetromodTransformer.getInstance();
        transformer.clearRedirectsForTesting();
        new Forge_1_20_to_NeoForge_1_21().registerRedirects(transformer);
    }

    @AfterEach
    void restore() throws Exception {
        McReflect.setForceNeoForge(false);
        RetromodTransformer.getInstance().clearRedirectsForTesting();
        cliTarget.set(null, savedCliTarget);
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
    }

    @Test
    void theRuntimeKeepsTheForgeBranchOfAJarBuiltForBothLoaders() throws IOException {
        Path out = new ForgeModTransformer(HOST).transformMod(twoLoaderJar(), Files.createDirectory(dir.resolve("out")));

        assertNotNull(out);
        assertForgeBranchKept(readEntries(Files.readAllBytes(out)));
    }

    @Test
    void theCliKeepsTheForgeBranchOfAJarBuiltForBothLoaders() throws Exception {
        Path input = twoLoaderJar();
        Path output = dir.resolve("cli-output.jar");

        cliTransform(input, output);

        assertForgeBranchKept(readEntries(Files.readAllBytes(output)));
    }

    @Test
    void aForgeOnlyJarTranslatedAfterwardsStillBecomesANeoForgeMod() throws IOException {
        // The answer belongs to each jar, so the jar before does not decide it.
        Path outDir = Files.createDirectory(dir.resolve("out"));
        assertNotNull(new ForgeModTransformer(HOST).transformMod(twoLoaderJar(), outDir));

        Path out = new ForgeModTransformer(HOST).transformMod(forgeOnlyJar(), outDir);

        assertNotNull(out);
        String entry = readEntries(Files.readAllBytes(out)).get("oneloader/OneLoader.class");
        assertTrue(entry.contains(NEOFORGE_MOD), "a Forge mod's @Mod becomes NeoForge's on NeoForge");
        assertFalse(entry.contains(FORGE_MOD), "no Forge @Mod is left in a Forge-only mod");
    }

    @Test
    void onlyForgesEntryNamesAreKept() throws IOException {
        Path jar = twoLoaderJar();

        assertTrue(ForgeBranchGuard.keepsForgeName("net/minecraftforge/fml/common/Mod", jar));
        assertTrue(ForgeBranchGuard.keepsForgeName("net/minecraftforge/fml/common/Mod$EventBusSubscriber", jar));
        assertFalse(ForgeBranchGuard.keepsForgeName("net/minecraftforge/common/MinecraftForge", jar),
                "the Forge branch's other names follow their redirects as before");
        assertFalse(ForgeBranchGuard.keepsForgeName("net/minecraftforge/fml/common/Mod", forgeOnlyJar()));
        assertFalse(ForgeBranchGuard.keepsForgeName("net/minecraftforge/fml/common/Mod", null));
    }

    private static void assertForgeBranchKept(Map<String, String> entries) {
        String neoToml = entries.get(ForgeTomlChoice.NEOFORGE_TOML);
        assertNotNull(neoToml, "the jar keeps its neoforge.mods.toml");
        assertTrue(neoToml.contains("NeoForge build"), "the NeoForge build's metadata ships: " + neoToml);

        String forgeEntry = entries.get("twoloaders/TwoLoadersForge.class");
        assertTrue(forgeEntry.contains(FORGE_MOD), "the Forge entry class keeps Forge's @Mod");
        assertFalse(forgeEntry.contains(NEOFORGE_MOD), "NeoForge would construct the Forge entry class too");

        String forgeEvents = entries.get("twoloaders/forge/ForgeEvents.class");
        assertTrue(forgeEvents.contains(FORGE_SUBSCRIBER), "the Forge subscriber keeps Forge's annotation");
        assertFalse(forgeEvents.contains(NEOFORGE_SUBSCRIBER), "NeoForge would subscribe the Forge listener class");

        assertTrue(entries.get("twoloaders/TwoLoadersNeoForge.class").contains(NEOFORGE_MOD));
    }

    private static void cliTransform(Path input, Path output) throws Exception {
        ModVersionInfo info = new ModVersionDetector().detectVersion(input);
        assertEquals("neoforge", info.modLoaderType(), "the jar is read through its NeoForge metadata");
        Method transform = RetromodCli.class.getDeclaredMethod("transformJar", Path.class,
                Path.class, RetromodTransformer.class, ModVersionInfo.class);
        transform.setAccessible(true);
        // The single-mod and batch commands set the mod's version and jar before they call transformJar.
        RetromodTransformer transformer = RetromodTransformer.getInstance();
        transformer.setModSourceVersion(info.targetMcVersion());
        transformer.setModSourceJar(input);
        try {
            transform.invoke(null, input, output, transformer, info);
        } finally {
            transformer.setModSourceVersion(null);
        }
    }

    /** A 26.3 jar shaped like Collective: both tomls, and the Forge entry class listed before the NeoForge one. */
    private Path twoLoaderJar() throws IOException {
        Path jar = dir.resolve("twoloaders.jar");
        if (Files.exists(jar)) return jar;
        try (OutputStream file = Files.newOutputStream(jar); JarOutputStream out = new JarOutputStream(file)) {
            put(out, ForgeTomlChoice.NEOFORGE_TOML, toml("twoloaders", "NeoForge build", "type=\"required\""));
            put(out, ForgeTomlChoice.FORGE_TOML, toml("twoloaders", "Forge build", "mandatory=true"));
            put(out, "twoloaders/TwoLoadersForge.class", modClass("twoloaders/TwoLoadersForge", FORGE_MOD, "twoloaders"));
            put(out, "twoloaders/forge/ForgeEvents.class", forgeSubscriber("twoloaders/forge/ForgeEvents"));
            put(out, "twoloaders/TwoLoadersNeoForge.class",
                    modClass("twoloaders/TwoLoadersNeoForge", NEOFORGE_MOD, "twoloaders"));
        }
        return jar;
    }

    private Path forgeOnlyJar() throws IOException {
        Path jar = dir.resolve("oneloader.jar");
        if (Files.exists(jar)) return jar;
        try (OutputStream file = Files.newOutputStream(jar); JarOutputStream out = new JarOutputStream(file)) {
            put(out, ForgeTomlChoice.FORGE_TOML, toml("oneloader", "Forge only", "mandatory=true"));
            put(out, "oneloader/OneLoader.class", modClass("oneloader/OneLoader", FORGE_MOD, "oneloader"));
        }
        return jar;
    }

    private static byte[] toml(String modId, String displayName, String requirement) {
        return ("modLoader=\"javafml\"\nloaderVersion=\"[1,)\"\nlicense=\"MIT\"\n[[mods]]\nmodId=\"" + modId + "\"\n"
                + "version=\"1.0\"\ndisplayName=\"" + displayName + "\"\n[[dependencies." + modId + "]]\n"
                + "modId=\"minecraft\"\n" + requirement + "\nversionRange=\"[26.3]\"\n")
                .getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] modClass(String name, String modAnnotation, String modId) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
        AnnotationVisitor mod = cw.visitAnnotation(modAnnotation, true);
        mod.visit("value", modId);
        mod.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] forgeSubscriber(String name) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
        AnnotationVisitor subscriber = cw.visitAnnotation(FORGE_SUBSCRIBER, true);
        subscriber.visit("modid", "twoloaders");
        subscriber.visitEnum("bus", "Lnet/minecraftforge/fml/common/Mod$EventBusSubscriber$Bus;", "FORGE");
        subscriber.visitEnd();
        // Two static handlers in Forge 26's form, as Spawn Animations' Forge subscriber has.
        for (String handler : new String[] {"onServerStarting", "onServerStopping"}) {
            MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, handler,
                    "(Lnet/minecraftforge/event/server/ServerStartingEvent;)V", null, null);
            mv.visitAnnotation("Lnet/minecraftforge/eventbus/api/listener/SubscribeEvent;", true).visitEnd();
            mv.visitCode();
            mv.visitInsn(Opcodes.RETURN);
            mv.visitMaxs(0, 1);
            mv.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** Every entry of a jar, read as ISO-8859-1 text so class constants stay searchable. */
    private static Map<String, String> readEntries(byte[] jar) throws IOException {
        Map<String, String> entries = new HashMap<>();
        try (JarInputStream in = new JarInputStream(new ByteArrayInputStream(jar))) {
            for (JarEntry entry; (entry = in.getNextJarEntry()) != null; ) {
                entries.put(entry.getName(), new String(in.readAllBytes(), StandardCharsets.ISO_8859_1));
            }
        }
        return entries;
    }

    private static void put(JarOutputStream out, String name, byte[] bytes) throws IOException {
        out.putNextEntry(new JarEntry(name));
        out.write(bytes);
        out.closeEntry();
    }
}
