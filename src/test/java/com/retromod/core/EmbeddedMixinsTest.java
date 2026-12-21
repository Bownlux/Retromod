/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import com.retromod.shim.neoforge.LegacyNeoForge264Bridge;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** A mod whose old command listener reads NeoForge 26.4's event view gets Retromod's source hook, on every embed path. */
class EmbeddedMixinsTest {

    private static final String EVENT = "net/neoforged/neoforge/event/CommandEvent";
    private static final String RESULTS = "Lcom/mojang/brigadier/ParseResults;";
    private static final String VIEW = LegacyNeoForge264Bridge.COMMAND_RESULTS;
    private static final String KEY = "oldmod-neoforge-26.3.jar";
    private static final String NEO_TOML = "META-INF/neoforge.mods.toml";
    private static final String FORGE_TOML = "META-INF/mods.toml";
    private static final String TOML = "modLoader = \"javafml\"\nloaderVersion = \"[1,)\"\n[[mods]]\nmodId = \"oldmod\"\n"
            + "[[dependencies.oldmod]]\nmodId = \"minecraft\"\ntype = \"required\"\nversionRange = \"[26.3,)\"\n";
    private static final Path HOST_NEO_264 = Path.of(System.getProperty("user.home"),
            "Development/Minecraft/RetroMod/.retromod-work/issuetest/v264/h264neo");

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @TempDir Path dir;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        transformer.clearRedirectsForTesting();
    }

    @Test
    @DisplayName("The nested-jar path adds the hook, its config, and a [[mixins]] entry after the toml's last table")
    void nestedJarGetsTheHook() throws Exception {
        Map<String, byte[]> out = entries(SyntheticEmbedder.embedIntoJarBytes(oldMod(NEO_TOML, TOML), KEY, transformer).jarBytes());
        assertHook(out, NEO_TOML);
    }

    @Test
    @DisplayName("The CLI and AOT jar path adds the same hook")
    void jarFileGetsTheHook() throws Exception {
        Path jar = dir.resolve(KEY);
        Files.write(jar, oldMod(NEO_TOML, TOML));
        assertTrue(SyntheticEmbedder.embedIntoJar(jar, KEY, transformer) > 0);
        assertHook(entries(Files.readAllBytes(jar)), NEO_TOML);
    }

    @Test
    @DisplayName("The runtime path over an extracted Forge mod lists the hook in mods.toml, which the NeoForge promotion keeps")
    void extractedForgeModGetsTheHook() throws Exception {
        Path mod = dir.resolve("mod");
        for (Map.Entry<String, byte[]> entry : entries(oldMod(FORGE_TOML, TOML)).entrySet()) {
            Path file = mod.resolve(entry.getKey());
            Files.createDirectories(file.getParent());
            Files.write(file, entry.getValue());
        }
        assertTrue(SyntheticEmbedder.embed(mod, KEY, transformer) > 0);
        Map<String, byte[]> out = new LinkedHashMap<>();
        try (var files = Files.walk(mod)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                out.put(mod.relativize(file).toString().replace('\\', '/'), Files.readAllBytes(file));
            }
        }
        assertHook(out, FORGE_TOML);
        String promoted = ForgeModTransformer.promoteTomlContentForNeoForge(new String(out.get(FORGE_TOML), StandardCharsets.UTF_8));
        assertTrue(promoted.contains("config = \"" + EmbeddedMixins.configName(SyntheticEmbedder.embeddedBase(KEY)) + "\""));
    }

    @Test
    @DisplayName("No hook without a toml, with a static mixins array, or for a mod that does not read the view")
    void noHookWhereItCannotBeListedOrIsNotNeeded() throws Exception {
        String hook = SyntheticEmbedder.embeddedBase(KEY) + "mixins/CommandSource264.class";
        Map<String, byte[]> noToml = entries(SyntheticEmbedder.embedIntoJarBytes(oldMod(null, null), KEY, transformer).jarBytes());
        assertTrue(noToml.containsKey(SyntheticEmbedder.embeddedBase(KEY) + VIEW + ".class"), "the view is still embedded");
        assertFalse(noToml.containsKey(hook));
        byte[] staticArray = oldMod(NEO_TOML, TOML + "mixins = [\"oldmod.mixins.json\"]\n");
        Map<String, byte[]> listed = entries(SyntheticEmbedder.embedIntoJarBytes(staticArray, KEY, transformer).jarBytes());
        assertFalse(listed.containsKey(hook));
        assertEquals(TOML + "mixins = [\"oldmod.mixins.json\"]\n", new String(listed.get(NEO_TOML), StandardCharsets.UTF_8));
        assertTrue(EmbeddedMixins.entries(SyntheticEmbedder.embeddedBase(KEY), java.util.Set.of("com/retromod/legacyapi/Other"),
                Map.of(), Map.of(NEO_TOML, TOML.getBytes(StandardCharsets.UTF_8)), KEY).isEmpty());
    }

    @Test
    @DisplayName("The hook's handler fits 26.4's static Commands.performCommand, which NeoForge's patch keeps")
    void hookFitsTheHost() throws Exception {
        Path client = HOST_NEO_264.resolve("client-26.4.jar");
        assumeTrue(Files.isRegularFile(client), "the 26.4 host is local test material");
        Map<String, byte[]> out = entries(SyntheticEmbedder.embedIntoJarBytes(oldMod(NEO_TOML, TOML), KEY, transformer).jarBytes());
        ClassNode hook = node(out.get(SyntheticEmbedder.embeddedBase(KEY) + "mixins/CommandSource264.class"));
        MethodNode handler = hook.methods.stream().filter(m -> m.name.startsWith("retromod$")).findFirst().orElseThrow();
        String selector = (String) ((List<?>) value(annotation(handler.visibleAnnotations, "Inject"), "method")).get(0);
        ClassNode commands;
        try (ZipFile jar = new ZipFile(client.toFile())) {
            commands = node(jar.getInputStream(jar.getEntry("net/minecraft/commands/Commands.class")).readAllBytes());
        }
        MethodNode target = commands.methods.stream().filter(m -> selector.equals(m.name + m.desc)).findFirst().orElse(null);
        assertNotNull(target, "the host declares " + selector);
        assertTrue((target.access & Opcodes.ACC_STATIC) != 0);
        // Mixin hands a static @Inject handler the target's arguments and then the callback.
        Type[] targetArgs = Type.getArgumentTypes(target.desc);
        Type[] handlerArgs = Type.getArgumentTypes(handler.desc);
        assertEquals(targetArgs.length + 1, handlerArgs.length);
        for (int i = 0; i < targetArgs.length; i++) assertEquals(targetArgs[i], handlerArgs[i]);
        assertEquals("org/spongepowered/asm/mixin/injection/callback/CallbackInfo", handlerArgs[targetArgs.length].getInternalName());
    }

    // ---- assertions ----

    private static void assertHook(Map<String, byte[]> out, String toml) {
        String base = SyntheticEmbedder.embeddedBase(KEY);
        String view = base + VIEW;
        String config = EmbeddedMixins.configName(base);
        assertNotNull(out.get(view + ".class"), "the view is embedded");
        // The config at the jar root names the one mixin in its own package.
        String json = new String(out.get(config), StandardCharsets.UTF_8);
        assertTrue(json.contains("\"package\": \"" + (base + "mixins").replace('/', '.') + "\""), json);
        assertTrue(json.contains("\"mixins\": [\"CommandSource264\"]"), json);
        assertTrue(json.contains("\"required\": false"), json);
        // The toml lists it in a table of its own after the dependency block, which keeps its keys.
        String text = new String(out.get(toml), StandardCharsets.UTF_8);
        assertTrue(text.startsWith(TOML), "the mod's own toml is kept as it was");
        assertTrue(text.substring(TOML.length()).contains("[[mixins]]"));
        assertTrue(text.endsWith("config = \"" + config + "\"\n"), text);
        String[] lines = text.split("\n");
        String[] blocks = ForgeModTransformer.dependencyModIds(lines);
        for (int i = List.of(lines).indexOf("[[mixins]]"); i < lines.length; i++) {
            assertEquals(null, blocks[i], "the [[mixins]] table ends the dependency block at line " + i);
        }
        // The mixin targets Commands with Mojang names and calls the mod's own copy of the view.
        ClassNode hook = node(out.get(base + "mixins/CommandSource264.class"));
        AnnotationNode mixin = annotation(hook.invisibleAnnotations, "Mixin");
        assertEquals(List.of(Type.getObjectType("net/minecraft/commands/Commands")), value(mixin, "value"));
        assertEquals(Boolean.FALSE, value(mixin, "remap"));
        MethodNode handler = hook.methods.stream().filter(m -> m.name.startsWith("retromod$")).findFirst().orElseThrow();
        assertEquals(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, handler.access, "Mixin refuses a static mixin method that is not private");
        AnnotationNode inject = annotation(handler.visibleAnnotations, "Inject");
        assertEquals(Integer.valueOf(0), value(inject, "require"));
        AnnotationNode at = (AnnotationNode) ((List<?>) value(inject, "at")).get(0);
        assertEquals("HEAD", value(at, "value"));
        MethodInsnNode call = null;
        for (var insn : handler.instructions) if (insn instanceof MethodInsnNode m) call = m;
        assertNotNull(call);
        assertEquals(view, call.owner);
        String desc = call.desc;
        ClassNode embeddedView = node(out.get(view + ".class"));
        assertTrue(embeddedView.methods.stream().anyMatch(m -> m.name.equals("remember") && m.desc.equals(desc)
                && (m.access & Opcodes.ACC_STATIC) != 0), "the embedded view declares remember" + desc);
    }

    // ---- fixtures ----

    /** A NeoForge 26.3 mod whose listener reads and hands back the command event's parse results, translated for 26.4. */
    private byte[] oldMod(String tomlName, String toml) throws IOException {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        LegacyNeoForge264Bridge.register(transformer);
        byte[] listener = transformer.transformClass(listener(), "oldmod/Listener.class");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes)) {
            if (tomlName != null) put(out, tomlName, toml.getBytes(StandardCharsets.UTF_8));
            put(out, "oldmod/Listener.class", listener);
        }
        return bytes.toByteArray();
    }

    private static byte[] listener() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, "oldmod/Listener", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "onCommand", "(L" + EVENT + ";)V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, EVENT, "getParseResults", "()" + RESULTS, false);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, EVENT, "setParseResults", "(" + RESULTS + ")V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void put(ZipOutputStream out, String name, byte[] data) throws IOException {
        out.putNextEntry(new ZipEntry(name));
        out.write(data);
        out.closeEntry();
    }

    private static Map<String, byte[]> entries(byte[] jar) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(jar))) {
            for (ZipEntry entry; (entry = in.getNextEntry()) != null; ) entries.put(entry.getName(), in.readAllBytes());
        }
        return entries;
    }

    private static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static AnnotationNode annotation(List<AnnotationNode> annotations, String simpleName) {
        return annotations.stream().filter(a -> a.desc.endsWith("/" + simpleName + ";")).findFirst().orElseThrow();
    }

    private static Object value(AnnotationNode annotation, String key) {
        for (int i = 0; i < annotation.values.size(); i += 2) {
            if (annotation.values.get(i).equals(key)) return annotation.values.get(i + 1);
        }
        return null;
    }
}
