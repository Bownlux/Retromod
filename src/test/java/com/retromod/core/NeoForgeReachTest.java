/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import com.retromod.cli.RetromodCli;
import com.retromod.embedder.ModVersionInfo;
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
import java.util.Set;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarInputStream;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Forge branch of a jar built for Forge and NeoForge keeps its Forge names; what NeoForge reaches is translated as before. */
class NeoForgeReachTest {

    private static final String HOST = "26.4";
    private static final String FORGE_EVENT = "net/minecraftforge/fml/event/lifecycle/FMLLoadCompleteEvent";
    private static final String NEO_EVENT = "net/neoforged/fml/event/lifecycle/FMLLoadCompleteEvent";
    private static final String FORGE_SPEC = "net/minecraftforge/common/ForgeConfigSpec";
    private static final String NEO_SPEC = "net/neoforged/neoforge/common/ModConfigSpec";
    private static final String FORGE_CONTEXT = "net/minecraftforge/fml/javafmlmod/FMLJavaModLoadingContext";
    private static final String NEO_CONTEXT = "net/neoforged/fml/javafmlmod/FMLJavaModLoadingContext";
    private static final String NEO_STAND_IN = "net/neoforged/neoforge/common/RemovedHelper";
    private static final String FORGE_MOD = "Lnet/minecraftforge/fml/common/Mod;";
    private static final String NEOFORGE_MOD = "Lnet/neoforged/fml/common/Mod;";
    // The NeoForge side's classes: reached from its entry class, its mixin config, a service and a plugin list.
    private static final Set<String> NEOFORGE_SIDE = Set.of("two/neoforge/NeoConfig", "two/neoforge/NeoMixin",
            "two/neoforge/ServiceImpl", "two/neoforge/ListedPlugin");
    // The Forge side's classes: its entry class, the entry's listener and the plugin of the config only the manifest names.
    private static final Set<String> FORGE_SIDE = Set.of("two/TwoForge", "two/forge/ForgeEvents", "two/forge/ForgeMixinPlugin");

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
        McReflect.setForceNeoForge(true);
        RetromodVersion.TARGET_MC_VERSION = HOST;
        cliTarget.set(null, HOST);
        RetromodTransformer transformer = RetromodTransformer.getInstance();
        transformer.clearRedirectsForTesting();
        // Two Forge names the Forge-to-NeoForge chain renames for every mod.
        transformer.registerClassRedirect(FORGE_EVENT, NEO_EVENT);
        transformer.registerClassRedirect(FORGE_SPEC, NEO_SPEC);
    }

    @AfterEach
    void restore() throws Exception {
        McReflect.setForceNeoForge(false);
        RetromodTransformer.getInstance().clearRedirectsForTesting();
        cliTarget.set(null, savedCliTarget);
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
    }

    @Test
    void theForgeBranchIsWhatNeoForgeNeverReaches() throws IOException {
        try (JarFile jar = new JarFile(twoLoaderJar().toFile())) {
            Set<String> branch = NeoForgeReach.forgeBranch(jar, false);
            assertEquals(FORGE_SIDE, branch, "only Forge-naming classes NeoForge cannot reach");
        }
        try (JarFile jar = new JarFile(twoLoaderJar().toFile())) {
            // An older mod's manifest configs load on NeoForge, so their plugin is NeoForge's too.
            assertEquals(Set.of("two/TwoForge", "two/forge/ForgeEvents"), NeoForgeReach.forgeBranch(jar, true));
        }
    }

    @Test
    void forgesEntryAnnotationAloneMarksAJarBuiltForForge() throws IOException {
        // No Forge toml, so only the byte search for Forge's @Mod lets the classes be read at all.
        Path jar = dir.resolve("annotated.jar");
        try (OutputStream file = Files.newOutputStream(jar); JarOutputStream out = new JarOutputStream(file)) {
            put(out, ForgeTomlChoice.NEOFORGE_TOML, toml("type=\"required\"").getBytes(StandardCharsets.UTF_8));
            put(out, "two/TwoNeoForge.class", entryClass("two/TwoNeoForge", NEOFORGE_MOD, "two/neoforge/NeoConfig"));
            put(out, "two/TwoForge.class", entryClass("two/TwoForge", FORGE_MOD, "two/forge/ForgeEvents"));
            put(out, "two/neoforge/NeoConfig.class", naming("two/neoforge/NeoConfig", FORGE_SPEC));
            put(out, "two/forge/ForgeEvents.class", naming("two/forge/ForgeEvents", FORGE_EVENT));
        }
        try (JarFile file = new JarFile(jar.toFile())) {
            assertEquals(Set.of("two/TwoForge", "two/forge/ForgeEvents"), NeoForgeReach.forgeBranch(file, false));
        }
    }

    @Test
    void onlyANeoForgeTargetHasAForgeBranch() throws IOException {
        // The loader is part of the remembered answer, so switching the offline target reads the jar again.
        McReflect.setForceNeoForge(false);
        assertTrue(ForgeBranchGuard.branchFor(twoLoaderJar(), "26.3").isEmpty(), "no Forge branch off NeoForge");
        McReflect.setForceNeoForge(true);
        assertEquals(FORGE_SIDE, ForgeBranchGuard.branchFor(twoLoaderJar(), "26.3"), "the branch on a NeoForge target");
    }

    @Test
    void aJarBuiltOnlyForNeoForgeHasNoForgeBranch() throws IOException {
        // Other mods may call a NeoForge library's classes, which no scan of the library can see.
        try (JarFile jar = new JarFile(neoForgeOnlyJar().toFile())) {
            assertTrue(NeoForgeReach.forgeBranch(jar, false).isEmpty());
        }
    }

    @Test
    void manifestConfigsLoadOnlyWhereTheHostOrRetromodReadsThem() {
        assertFalse(NeoForgeReach.manifestConfigsLoad("26.4", "26.3"), "a 26.3 mod's toml lists its own configs");
        assertFalse(NeoForgeReach.manifestConfigsLoad("26.4", null), "nothing is copied for a mod of unknown version");
        assertTrue(NeoForgeReach.manifestConfigsLoad("26.4", "1.21.1"), "Retromod copies a 1.21.1 mod's configs");
        assertTrue(NeoForgeReach.manifestConfigsLoad("1.21.1", "1.21.1"), "NeoForge 1.21.1 reads the manifest itself");
    }

    @Test
    void theRuntimeKeepsTheForgeBranchOnForgeNamesAndTranslatesTheRest() throws IOException {
        Path out = new ForgeModTransformer(HOST).transformMod(twoLoaderJar(), Files.createDirectory(dir.resolve("out")));

        assertNotNull(out);
        assertBranches(readEntries(Files.readAllBytes(out)));
    }

    @Test
    void theCliKeepsTheForgeBranchOnForgeNamesAndTranslatesTheRest() throws Exception {
        Path output = dir.resolve("cli-output.jar");

        cliTransform(twoLoaderJar(), output);

        assertBranches(readEntries(Files.readAllBytes(output)));
    }

    @Test
    void aNeoForgeOnlyJarKeepsEveryRedirect() throws Exception {
        Path output = dir.resolve("library-output.jar");

        cliTransform(neoForgeOnlyJar(), output);

        String api = readEntries(Files.readAllBytes(output)).get("lib/api/ForgeApi.class");
        assertTrue(api.contains(NEO_SPEC), "a library class nothing in its jar reaches is still translated");
        assertFalse(api.contains(FORGE_SPEC));
    }

    @Test
    void theEmbedKeepsTheForgeBranchOnForgeNamesWhenTheNeoForgeSideEmbedsAStandIn() throws Exception {
        // As in Collective: the Forge branch names a Forge class whose rename ends at a stand-in nothing else names,
        // and the NeoForge side names another stand-in, so the embed remaps every class of the jar.
        RetromodTransformer transformer = RetromodTransformer.getInstance();
        transformer.registerClassRedirect(FORGE_CONTEXT, NEO_CONTEXT);
        transformer.registerSyntheticClass(NEO_CONTEXT, standIn(NEO_CONTEXT));
        transformer.registerSyntheticClass(NEO_STAND_IN, standIn(NEO_STAND_IN));
        Path input = dir.resolve("embed.jar");
        Files.copy(twoLoaderJar(), input);
        addEntries(input, Map.of("two/forge/ForgeSetup.class", naming("two/forge/ForgeSetup", FORGE_CONTEXT),
                "two/neoforge/NeoConfig.class", naming("two/neoforge/NeoConfig", NEO_STAND_IN)));
        Path output = dir.resolve("embed-output.jar");

        cliTransform(input, output);
        // The CLI embeds while the mod's version and jar are still set.
        transformer.setModSourceVersion("26.3");
        transformer.setModSourceJar(input);
        try {
            SyntheticEmbedder.embedIntoJarOrDiscard(output, "embed.jar", transformer, SyntheticLibraries.NONE);
        } finally {
            transformer.setModSourceVersion(null);
        }

        assertStandInsOnlyOutsideTheBranch(readEntries(Files.readAllBytes(output)));
        // The runtime path embeds into the extracted folder instead of the jar.
        Path runtime = new ForgeModTransformer(HOST).transformMod(input, Files.createDirectory(dir.resolve("runtime")));
        assertNotNull(runtime, "the runtime keeps the jar");
        assertStandInsOnlyOutsideTheBranch(readEntries(Files.readAllBytes(runtime)));
    }

    private static void assertStandInsOnlyOutsideTheBranch(Map<String, String> entries) {
        String forgeSetup = entries.get("two/forge/ForgeSetup.class");
        assertTrue(forgeSetup.contains(FORGE_CONTEXT), "the Forge branch keeps Forge's name through the embed");
        assertFalse(forgeSetup.contains("net/neoforged/"), "no half-renamed stand-in is left for the jar to miss");
        Set<String> neoConfig = classNames(entries.get("two/neoforge/NeoConfig.class"));
        assertFalse(neoConfig.contains(NEO_STAND_IN), "the NeoForge side names its embedded copy");
        assertTrue(neoConfig.stream().anyMatch(name -> name.startsWith(SyntheticEmbedder.PREFIX)
                && name.endsWith(NEO_STAND_IN)), neoConfig.toString());
    }

    // The classes a class file names, read from its constant pool.
    private static Set<String> classNames(String classFile) {
        Set<String> types = new java.util.HashSet<>();
        NeoForgeReach.ConstantPool.read(classFile.getBytes(StandardCharsets.ISO_8859_1), types, new java.util.ArrayList<>());
        return types;
    }

    private static void assertBranches(Map<String, String> entries) {
        for (String forgeClass : FORGE_SIDE) {
            String bytes = entries.get(forgeClass + ".class");
            assertNotNull(bytes, forgeClass);
            assertFalse(bytes.contains("net/neoforged/"), forgeClass + " keeps Forge's names, as on its own host");
        }
        assertTrue(entries.get("two/forge/ForgeEvents.class").contains(FORGE_EVENT));
        assertTrue(entries.get("two/forge/ForgeMixinPlugin.class").contains(FORGE_SPEC));
        for (String neoClass : NEOFORGE_SIDE) {
            String bytes = entries.get(neoClass + ".class");
            assertNotNull(bytes, neoClass);
            assertTrue(bytes.contains(NEO_SPEC), neoClass + " still takes the config redirect it needs on NeoForge");
            assertFalse(bytes.contains(FORGE_SPEC), neoClass);
        }
    }

    private static void cliTransform(Path input, Path output) throws Exception {
        ModVersionInfo info = new ModVersionDetector().detectVersion(input);
        assertEquals("neoforge", info.modLoaderType(), "the jar is read through its NeoForge metadata");
        Method transform = RetromodCli.class.getDeclaredMethod("transformJar", Path.class,
                Path.class, RetromodTransformer.class, ModVersionInfo.class);
        transform.setAccessible(true);
        RetromodTransformer transformer = RetromodTransformer.getInstance();
        transformer.setModSourceVersion(info.targetMcVersion());
        transformer.setModSourceJar(input);
        try {
            transform.invoke(null, input, output, transformer, info);
        } finally {
            transformer.setModSourceVersion(null);
        }
    }

    /** A 26.3 jar shaped like Collective, with a NeoForge side reached four ways and a Forge side reached by none. */
    private Path twoLoaderJar() throws IOException {
        Path jar = dir.resolve("two.jar");
        if (Files.exists(jar)) return jar;
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().putValue("MixinConfigs", "two_forge.mixins.json");
        try (OutputStream file = Files.newOutputStream(jar); JarOutputStream out = new JarOutputStream(file, manifest)) {
            put(out, ForgeTomlChoice.NEOFORGE_TOML, (toml("type=\"required\"")
                    + "[[mixins]]\nconfig=\"two_neoforge.mixins.json\"\n").getBytes(StandardCharsets.UTF_8));
            put(out, ForgeTomlChoice.FORGE_TOML, toml("mandatory=true").getBytes(StandardCharsets.UTF_8));
            put(out, "two_neoforge.mixins.json", mixinConfig("two.neoforge", "NeoMixin", null));
            put(out, "two_forge.mixins.json", mixinConfig("two.forge", "ForgeMixin", "two.forge.ForgeMixinPlugin"));
            put(out, "META-INF/services/other.mod.Api", "two.neoforge.ServiceImpl\n".getBytes(StandardCharsets.UTF_8));
            put(out, "plugins.json", "{\"plugins\": [\"two.neoforge.ListedPlugin\"]}".getBytes(StandardCharsets.UTF_8));
            put(out, "two/TwoNeoForge.class", entryClass("two/TwoNeoForge", NEOFORGE_MOD, "two/neoforge/NeoConfig"));
            put(out, "two/TwoForge.class", entryClass("two/TwoForge", FORGE_MOD, "two/forge/ForgeEvents"));
            put(out, "two/neoforge/NeoConfig.class", naming("two/neoforge/NeoConfig", FORGE_SPEC));
            put(out, "two/neoforge/NeoMixin.class", naming("two/neoforge/NeoMixin", FORGE_SPEC));
            put(out, "two/neoforge/ServiceImpl.class", naming("two/neoforge/ServiceImpl", FORGE_SPEC));
            put(out, "two/neoforge/ListedPlugin.class", naming("two/neoforge/ListedPlugin", FORGE_SPEC));
            put(out, "two/forge/ForgeEvents.class", naming("two/forge/ForgeEvents", FORGE_EVENT));
            put(out, "two/forge/ForgeMixinPlugin.class", naming("two/forge/ForgeMixinPlugin", FORGE_SPEC));
        }
        return jar;
    }

    /** A NeoForge library whose API class names a Forge type and is reached by nothing in its own jar. */
    private Path neoForgeOnlyJar() throws IOException {
        Path jar = dir.resolve("lib.jar");
        if (Files.exists(jar)) return jar;
        try (OutputStream file = Files.newOutputStream(jar); JarOutputStream out = new JarOutputStream(file)) {
            put(out, ForgeTomlChoice.NEOFORGE_TOML, toml("type=\"required\"").getBytes(StandardCharsets.UTF_8));
            put(out, "lib/Lib.class", entryClass("lib/Lib", NEOFORGE_MOD, null));
            put(out, "lib/api/ForgeApi.class", naming("lib/api/ForgeApi", FORGE_SPEC));
        }
        return jar;
    }

    private static String toml(String requirement) {
        return "modLoader=\"javafml\"\nloaderVersion=\"[1,)\"\nlicense=\"MIT\"\n[[mods]]\nmodId=\"two\"\nversion=\"1.0\"\n"
                + "[[dependencies.two]]\nmodId=\"minecraft\"\n" + requirement + "\nversionRange=\"[26.3]\"\n";
    }

    private static byte[] mixinConfig(String pkg, String mixin, String plugin) {
        String json = "{\"package\": \"" + pkg + "\", \"mixins\": [\"" + mixin + "\"]"
                + (plugin == null ? "" : ", \"plugin\": \"" + plugin + "\"") + "}";
        return json.getBytes(StandardCharsets.UTF_8);
    }

    // An entry class with a loader's @Mod whose constructor touches {@code uses}.
    private static byte[] entryClass(String name, String modAnnotation, String uses) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
        AnnotationVisitor mod = cw.visitAnnotation(modAnnotation, true);
        mod.visit("value", "two");
        mod.visitEnd();
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        if (uses != null) {
            init.visitMethodInsn(Opcodes.INVOKESTATIC, uses, "run", "()V", false);
        }
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    // A class whose static run() calls a method of {@code type}, so the type sits in its constant pool.
    private static byte[] naming(String name, String type) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
        MethodVisitor run = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "run", "()V", null, null);
        run.visitCode();
        run.visitInsn(Opcodes.ACONST_NULL);
        run.visitMethodInsn(Opcodes.INVOKEVIRTUAL, type, "toString", "()Ljava/lang/String;", false);
        run.visitInsn(Opcodes.POP);
        run.visitInsn(Opcodes.RETURN);
        run.visitMaxs(0, 0);
        run.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    // An empty public class standing in for one the host removed.
    private static byte[] standIn(String name) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
        cw.visitEnd();
        return cw.toByteArray();
    }

    // Rewrites {@code jar} with {@code replaced} entries put in place of, or beside, its own.
    private static void addEntries(Path jar, Map<String, byte[]> replaced) throws IOException {
        Map<String, byte[]> entries = new java.util.LinkedHashMap<>();
        Manifest manifest;
        try (JarInputStream in = new JarInputStream(Files.newInputStream(jar))) {
            manifest = in.getManifest();
            for (JarEntry entry; (entry = in.getNextJarEntry()) != null; ) entries.put(entry.getName(), in.readAllBytes());
        }
        entries.putAll(replaced);
        try (OutputStream file = Files.newOutputStream(jar); JarOutputStream out = new JarOutputStream(file, manifest)) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) put(out, entry.getKey(), entry.getValue());
        }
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
