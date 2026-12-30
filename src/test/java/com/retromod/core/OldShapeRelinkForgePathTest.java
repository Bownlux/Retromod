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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.*;

/** A Forge or NeoForge mod built for 26.1 gets its old vanilla calls relinked on the Forge runtime and CLI paths, outer jar and bundled jar alike. */
class OldShapeRelinkForgePathTest {

    private static final String TARGET = "26.4.1";
    private static final String FORMATTING = "net/minecraft/ChatFormatting";
    private static final String GET_BY_NAME = "(Ljava/lang/String;)L" + FORMATTING + ";";
    private static final String CHAT_CALLS = "minecraft/oldshape/v26_1/ChatCalls";
    private static final String NESTED = "META-INF/jarjar/library.jar";
    private static final String NEOFORGE_TOML = "META-INF/neoforge.mods.toml";
    private static final String NEOFORGE_ITEM = "net/neoforged/neoforge/common/extensions/IItemExtension";

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private Field indexField;
    private FuzzyMethodResolver savedIndex;
    private Field cliTarget;
    private String savedCliTarget;
    private String savedTarget;

    @TempDir
    Path tmp;

    @BeforeEach
    void saveState() throws Exception {
        indexField = RetromodTransformer.class.getDeclaredField("fuzzyResolver");
        indexField.setAccessible(true);
        savedIndex = (FuzzyMethodResolver) indexField.get(transformer);
        cliTarget = RetromodCli.class.getDeclaredField("TARGET_MC_VERSION");
        cliTarget.setAccessible(true);
        savedCliTarget = (String) cliTarget.get(null);
        savedTarget = RetromodVersion.TARGET_MC_VERSION;
        transformer.clearRedirectsForTesting();
        McReflect.setForceForge(false);
        McReflect.setForceNeoForge(true);
        cliTarget.set(null, TARGET);
        RetromodVersion.TARGET_MC_VERSION = TARGET;
    }

    @AfterEach
    void restoreState() throws Exception {
        McReflect.setForceNeoForge(false);
        cliTarget.set(null, savedCliTarget);
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        transformer.setModSourceVersion(null);
        transformer.clearRedirectsForTesting();
        transformer.clearJarClassBytesProvider();
        indexField.set(transformer, savedIndex);
    }

    @Test
    @DisplayName("Forge runtime: the outer and the bundled jar call the embedded rebuilt member on NeoForge's patched host")
    void forgeRuntimeRelinksBothJars() throws Exception {
        useHost(NEOFORGE_ITEM);
        Path output = new ForgeModTransformer(TARGET).transformMod(mod(NEOFORGE_TOML), Files.createDirectories(tmp.resolve("out")));
        assertNotNull(output, "the Forge runtime writes a jar");

        Map<String, byte[]> outer = read(Files.readAllBytes(output));
        assertRelinked(outer, "oldshape/mod/Main", "Forge runtime, outer jar");
        assertTrue(outer.keySet().stream().anyMatch(name -> name.startsWith("com/retromod/embedded/") && name.endsWith(CHAT_CALLS + ".class")),
                "the rebuilt class is copied into the translated jar: " + outer.keySet());
        Map<String, byte[]> nested = read(outer.get(NESTED));
        assertRelinked(nested, "oldshape/lib/Api", "Forge runtime, bundled jar");
        assertTrue(nested.keySet().stream().anyMatch(name -> name.endsWith(CHAT_CALLS + ".class")),
                "the bundled jar loads as its own mod file, so it carries its own copy");
    }

    @Test
    @DisplayName("Forge runtime: a vanilla index leaves the old call as it was, since it cannot show NeoForge's patches")
    void forgeRuntimeLeavesTheCallOnAVanillaIndex() throws Exception {
        useHost(null);
        Path output = new ForgeModTransformer(TARGET).transformMod(mod(NEOFORGE_TOML), Files.createDirectories(tmp.resolve("out")));
        assertNotNull(output);

        Map<String, byte[]> outer = read(Files.readAllBytes(output));
        assertEquals(FORMATTING, call(outer.get("oldshape/mod/Main.class")).owner);
        assertEquals(FORMATTING, call(read(outer.get(NESTED)).get("oldshape/lib/Api.class")).owner);
    }

    @Test
    @DisplayName("CLI: the outer and the bundled jar of a NeoForge mod are relinked for --target-loader neoforge")
    void cliRelinksBothJars() throws Exception {
        useHost(NEOFORGE_ITEM);
        Map<String, byte[]> outer = cliTransform(mod(NEOFORGE_TOML));

        // The batch embeds the outer jar's stand-ins after this step, so the call still names Retromod's own copy here.
        assertRelinked(outer, "oldshape/mod/Main", "CLI, outer jar");
        assertRelinked(read(outer.get(NESTED)), "oldshape/lib/Api", "CLI, bundled jar");
    }

    @Test
    @DisplayName("CLI: a Forge mod is relinked for --target-loader forge on Forge's patched game jar")
    void cliRelinksAForgeMod() throws Exception {
        McReflect.setForceNeoForge(false);
        McReflect.setForceForge(true);
        try {
            useHost("net/minecraftforge/common/extensions/IForgeItem");
            Map<String, byte[]> outer = cliTransform(mod("META-INF/mods.toml"));

            assertRelinked(outer, "oldshape/mod/Main", "CLI, Forge outer jar");
            assertRelinked(read(outer.get(NESTED)), "oldshape/lib/Api", "CLI, Forge bundled jar");
        } finally {
            McReflect.setForceForge(false);
        }
    }

    /** Runs the CLI's translation of one jar as the batch does, and reads the jar it wrote. */
    private Map<String, byte[]> cliTransform(Path input) throws Exception {
        Path output = tmp.resolve("cli-out.jar");
        ModVersionInfo info = new ModVersionDetector().detectVersion(input);
        assertNotNull(info, "the jar's metadata is readable");
        // The batch sets the source version before it translates each jar.
        transformer.setModSourceVersion(info.targetMcVersion());
        Method transform = RetromodCli.class.getDeclaredMethod("transformJar", Path.class, Path.class,
                RetromodTransformer.class, ModVersionInfo.class);
        transform.setAccessible(true);
        try {
            transform.invoke(null, input, output, transformer, info);
        } catch (InvocationTargetException failure) {
            if (failure.getCause() instanceof Exception cause) throw cause;
            throw failure;
        }
        return read(Files.readAllBytes(output));
    }

    // ---- Fixtures -----------------------------------------------------------------------------

    /** Puts a stand-in 26.4.1 game index in place: ChatFormatting without getByName, and an Item patched with {@code extension}, if any. */
    private void useHost(String extension) throws IOException, IllegalAccessException {
        Map<String, byte[]> game = new LinkedHashMap<>();
        game.put("net/minecraft/world/item/Item.class", gameClass("net/minecraft/world/item/Item", extension));
        game.put(FORMATTING + ".class", gameClass(FORMATTING, null));
        Path jar = tmp.resolve(extension == null ? "vanilla.jar" : "patched.jar");
        Files.write(jar, jarBytes(game));
        FuzzyMethodResolver index = new FuzzyMethodResolver();
        index.indexJar(jar);
        indexField.set(transformer, index);
    }

    /** A 26.1 mod with its metadata at {@code toml}, whose main class and bundled library both call the removed ChatFormatting.getByName. */
    private Path mod(String toml) throws IOException {
        Map<String, byte[]> library = new LinkedHashMap<>();
        library.put(toml, toml("library"));
        library.put("oldshape/lib/Api.class", caller("oldshape/lib/Api"));
        Map<String, byte[]> outer = new LinkedHashMap<>();
        outer.put(toml, toml("oldshapemod"));
        outer.put("oldshape/mod/Main.class", caller("oldshape/mod/Main"));
        outer.put(NESTED, jarBytes(library));
        return Files.write(tmp.resolve("oldshapemod-1.0.0.jar"), jarBytes(outer));
    }

    private static byte[] toml(String modId) {
        return ("modLoader=\"javafml\"\nloaderVersion=\"[1,)\"\nlicense=\"MIT\"\n[[mods]]\nmodId=\"" + modId
                + "\"\nversion=\"1.0.0\"\n[[dependencies." + modId + "]]\nmodId=\"minecraft\"\ntype=\"required\"\n"
                + "versionRange=\"[26.1,26.2)\"\nordering=\"NONE\"\nside=\"BOTH\"\n").getBytes(StandardCharsets.UTF_8);
    }

    /** {@code public static Object find(String name) { return ChatFormatting.getByName(name); }} */
    private static byte[] caller(String name) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
        MethodVisitor find = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "find", "(Ljava/lang/String;)Ljava/lang/Object;",
                null, null);
        find.visitCode();
        find.visitVarInsn(Opcodes.ALOAD, 0);
        find.visitMethodInsn(Opcodes.INVOKESTATIC, FORMATTING, "getByName", GET_BY_NAME, false);
        find.visitInsn(Opcodes.ARETURN);
        find.visitMaxs(0, 0);
        find.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] gameClass(String name, String extension) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object",
                extension == null ? null : new String[]{extension});
        writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null).visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static void assertRelinked(Map<String, byte[]> jar, String className, String path) {
        MethodInsnNode call = call(jar.get(className + ".class"));
        assertTrue(call.owner.endsWith(CHAT_CALLS), path + ": the call still names " + call.owner + "." + call.name + call.desc);
        assertEquals("getByName", call.name, path);
        assertEquals(GET_BY_NAME, call.desc, path);
    }

    /** The one call in {@code find}. */
    private static MethodInsnNode call(byte[] bytes) {
        assertNotNull(bytes, "the class is in the jar");
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        MethodNode find = node.methods.stream().filter(m -> m.name.equals("find")).findFirst().orElseThrow();
        List<MethodInsnNode> calls = new ArrayList<>();
        for (AbstractInsnNode insn : find.instructions) if (insn instanceof MethodInsnNode call) calls.add(call);
        assertEquals(1, calls.size());
        return calls.get(0);
    }

    private static byte[] jarBytes(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (JarOutputStream jar = new JarOutputStream(out)) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                jar.putNextEntry(new JarEntry(entry.getKey()));
                jar.write(entry.getValue());
                jar.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private static Map<String, byte[]> read(byte[] jar) throws IOException {
        assertNotNull(jar, "the bundled jar is still there");
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(jar))) {
            for (ZipEntry entry; (entry = in.getNextEntry()) != null; ) {
                if (!entry.isDirectory()) entries.putIfAbsent(entry.getName(), in.readAllBytes());
            }
        }
        return entries;
    }
}
