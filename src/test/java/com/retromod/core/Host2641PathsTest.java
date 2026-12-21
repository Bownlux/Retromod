/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import com.retromod.embedder.ModVersionInfo;
import com.retromod.shim.ShimRegistry;
import com.retromod.shim.common.RebuiltApiClasses;
import com.retromod.shim.fabric.Fabric_26_3_to_26_4;
import com.retromod.shim.forge.Forge_26_3_to_26_4;
import com.retromod.shim.neoforge.NeoForge_26_3_to_26_4;
import com.retromod.util.McReflect;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

import java.io.OutputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.ServiceLoader;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A 26.4.1 host gives each mod what a 26.4 host does, and Forge 26.4 and 26.4.1 hosts take Forge's 26.3 to 26.4 step. */
class Host2641PathsTest {

    // DyeColor's getters are one of the 26.3 to 26.4 step's repairs, so a call to one shows whether a mod took the step.
    private static final String DYE = "net/minecraft/world/item/DyeColor";
    private static final String DYE_TABLES = RebuiltApiClasses.ROOT + "minecraft/world/item/LegacyDyeColors";

    private final RetromodTransformer t = RetromodTransformer.getInstance();
    private final ShimRegistry registry = new ShimRegistry();
    private final String savedHost = RetromodVersion.TARGET_MC_VERSION;

    @BeforeEach
    void shims() {
        ServiceLoader.load(VersionShim.class).forEach(registry::register);
    }

    @AfterEach
    void reset() {
        t.clearRedirectsForTesting();
        t.setModSourceVersion(null);
        t.setModSourceJar(null);
        RetromodVersion.TARGET_MC_VERSION = savedHost;
        McReflect.setForceNeoForge(false);
    }

    @Test
    @DisplayName("Offline, a native 26.3 Fabric or NeoForge mod takes the 26.3 to 26.4 step for 26.4.1, a 26.4 mod none")
    void chainsReachTheStepFor2641() {
        assertEquals(List.of(Fabric_26_3_to_26_4.class), classes(registry.findShimChain("fabric", "26.3", "26.4.1")));
        assertTrue(classes(registry.findTranslationShims("neoforge", "26.3", "26.4.1", true))
                .contains(NeoForge_26_3_to_26_4.class), "the NeoForge chain holds the NeoForge step");
        assertEquals(List.of(), registry.findShimChain("fabric", "26.4", "26.4.1"), "26.4.1 is a patch of 26.4");
        assertEquals(List.of(), registry.findTranslationShims("neoforge", "26.4", "26.4.1", true));
    }

    @ParameterizedTest(name = "a Forge 26.3 mod on Forge {0}")
    @ValueSource(strings = {"26.4", "26.4.1"})
    @DisplayName("Forge 26.4 and 26.4.1 hosts register Forge's 26.3 to 26.4 step, and its chain holds it")
    void forgeHostsTakeTheForgeStep(String host) throws Exception {
        assertTrue(ShimRegistry.isAvailableOnHost(new Forge_26_3_to_26_4(), host));
        assertTrue(classes(registry.findShimChain("forge", "26.3", host)).contains(Forge_26_3_to_26_4.class));

        RetromodVersion.TARGET_MC_VERSION = host;
        RetromodForge.registerTransformRedirects(t);
        assertEquals(DYE_TABLES, dyeCallOwner("26.3", null), "a 26.3 Forge mod takes the step");
        assertEquals(DYE, dyeCallOwner(host, null), "a mod built for the host takes none");
    }

    @Test
    @DisplayName("The Fabric game on 26.4.1 gives a 26.3 mod the 26.4 step, and a 26.4 or 26.4.1 mod none")
    void fabricGameOn2641() throws Exception {
        RetromodVersion.TARGET_MC_VERSION = "26.4.1";
        GameRegistration.registerFabric("26.4.1");
        assertEquals(DYE_TABLES, dyeCallOwner("26.3", null));
        assertEquals(DYE, dyeCallOwner("26.4", null));
        assertEquals(DYE, dyeCallOwner("26.4.1", null));
    }

    @Test
    @DisplayName("The NeoForge game on 26.4.1 gives a 26.3 mod the 26.4 step, and a 26.4 mod none")
    void neoForgeGameOn2641(@TempDir Path dir) throws Exception {
        McReflect.setForceNeoForge(true);
        RetromodVersion.TARGET_MC_VERSION = "26.4.1";
        RetromodNeoForge.registerTransformRedirects(t);
        assertEquals(DYE_TABLES, dyeCallOwner("26.3", neoForgeJar(dir.resolve("a.jar"), "[26.3]")));
        assertEquals(DYE, dyeCallOwner("26.4", neoForgeJar(dir.resolve("b.jar"), "[26.4]")));
    }

    @Test
    @DisplayName("A 26.3 Fabric mod's metadata names 26.4.1, and so does a 26.4 mod's exact pin")
    void fabricMetadataNamesTheHost() throws Exception {
        assertTrue(fabricJson("26.3", "26.3").contains("\"minecraft\": \"26.4.1\""));
        assertTrue(fabricJson("26.4", "26.4").contains("\"minecraft\": \"26.4.1\""), "the exact pin is relaxed");
    }

    @Test
    @DisplayName("A NeoForge [26.3] or [26.4] pin opens at 26.4.1, and the jar is stamped for 26.4.1")
    void neoForgeMetadataNamesTheHost(@TempDir Path dir) throws Exception {
        McReflect.setForceNeoForge(true);
        RetromodVersion.TARGET_MC_VERSION = "26.4.1";
        for (String pin : new String[] {"[26.3]", "[26.4]"}) {
            String line = pin.substring(1, pin.length() - 1);
            Path out = new ForgeModTransformer("26.4.1").transformMod(neoForgeJar(dir.resolve("probe-" + line + ".jar"), pin),
                    Files.createDirectories(dir.resolve("out-" + line)));
            assertNotNull(out, "the jar translates");
            try (JarFile jar = new JarFile(out.toFile())) {
                String toml = new String(jar.getInputStream(jar.getJarEntry("META-INF/neoforge.mods.toml")).readAllBytes(),
                        StandardCharsets.UTF_8);
                assertTrue(toml.contains("versionRange = \"[26.4.1,)\""), pin + " became: " + toml);
                assertEquals("26.4.1", jar.getManifest().getMainAttributes().getValue("Retromod-Target-Version"));
            }
        }
    }

    @Test
    @DisplayName("A 26.4 mod needs no bytecode step on 26.4.1, a 26.3 mod does, and a 26.4.1 mod is left alone")
    void versionComparisons() throws Exception {
        assertFalse(info("26.4").needsTransformation("26.4.1"));
        assertTrue(info("26.3").needsTransformation("26.4.1"));
        assertFalse(info("26.4.1").needsTransformation("26.4.1"));
        // Fabric's pre-launch copies a jar pinned to the host unchanged and translates one pinned to 26.4.
        Method exact = RetromodPreLaunch.class.getDeclaredMethod("isExactVersionMatch", String.class, String.class);
        exact.setAccessible(true);
        RetromodPreLaunch preLaunch = new RetromodPreLaunch();
        assertTrue((Boolean) exact.invoke(preLaunch, "26.4.1", "26.4.1"));
        assertFalse((Boolean) exact.invoke(preLaunch, "26.4", "26.4.1"));
    }

    @Test
    @DisplayName("Forge 67 and 68 name 26.4 and 26.4.1, and Fabric API for 26.4.1 needs the loader 26.4's does")
    void loaderVersionsNameTheirRelease(@TempDir Path dir) throws Exception {
        assertEquals("26.4", forgeFloor(dir.resolve("a.jar"), 67));
        assertEquals("26.4.1", forgeFloor(dir.resolve("b.jar"), 68));
        assertEquals("0.20.0", FabricMetadataCompat.loaderCeiling("26.4.1"));
    }

    // The owner of the DyeColor.getTextColor() call in a probe class after the transformer ran for a mod of this version.
    private String dyeCallOwner(String modVersion, Path jar) {
        t.setModSourceVersion(modVersion);
        t.setModSourceJar(jar);
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "probe/Dyes", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_STATIC, "color", "(L" + DYE + ";)I", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, DYE, "getTextColor", "()I", false);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitMaxs(1, 1);
        mv.visitEnd();
        ClassNode node = new ClassNode();
        new ClassReader(t.transformClass(cw.toByteArray(), "probe/Dyes")).accept(node, 0);
        for (var insn : node.methods.stream().filter(m -> m.name.equals("color")).findFirst().orElseThrow().instructions) {
            if (insn instanceof MethodInsnNode call) return call.owner;
        }
        return null;
    }

    private static String fabricJson(String pin, String modVersion) throws Exception {
        String json = "{\"schemaVersion\":1,\"id\":\"probe\",\"version\":\"1.0\",\"depends\":{\"minecraft\": \"" + pin + "\"}}";
        Method update = FabricModTransformer.class.getDeclaredMethod("updateVersionRequirements", String.class, String.class);
        update.setAccessible(true);
        return (String) update.invoke(new FabricModTransformer("26.4.1"), json, modVersion);
    }

    private static Path neoForgeJar(Path jar, String pin) throws Exception {
        String toml = "modLoader=\"javafml\"\nloaderVersion=\"[1,)\"\nlicense=\"MIT\"\n"
                + "[[mods]]\nmodId=\"probe\"\nversion=\"1.0\"\n"
                + "[[dependencies.probe]]\nmodId=\"minecraft\"\ntype=\"required\"\nversionRange=\"" + pin + "\"\n";
        return writeJar(jar, "META-INF/neoforge.mods.toml", toml);
    }

    private static String forgeFloor(Path jar, int major) throws Exception {
        String toml = "modLoader=\"javafml\"\nloaderVersion=\"[" + major + ",)\"\n[[mods]]\nmodId=\"floor\"\n";
        return new ModVersionDetector().detectVersion(writeJar(jar, "META-INF/mods.toml", toml)).targetMcVersion();
    }

    private static Path writeJar(Path jar, String entry, String text) throws Exception {
        try (OutputStream out = Files.newOutputStream(jar); JarOutputStream zip = new JarOutputStream(out)) {
            zip.putNextEntry(new JarEntry(entry));
            zip.write(text.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return jar;
    }

    private static ModVersionInfo info(String version) {
        return new ModVersionInfo("probe", "1.0", version, "fabric", "1", java.util.Set.of(), java.util.Set.of(), false);
    }

    private static List<Class<?>> classes(List<VersionShim> shims) {
        return shims.stream().<Class<?>>map(Object::getClass).toList();
    }
}
