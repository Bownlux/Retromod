/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import com.retromod.util.ArchiveLimits;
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
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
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
import static org.objectweb.asm.Opcodes.*;

/** A mod that hands a stand-in to a library it bundles uses that library's copy, unless the library is installed on its own. */
class BundledJarStandInsTest {

    private static final String SOURCE = "com/retromod/generated/fixture/LegacyBufferSource";
    private static final String SOURCE_HELPER = "com/retromod/generated/fixture/LegacyBufferSourceHelper";
    private static final String RENDERER = "lib/render/HighlightRenderer";
    private static final String MIXIN = "outer/mixin/LevelRendererHook";
    private static final String ADDON = "addon/OutlineOverlay";
    private static final String RENDER = "(L" + SOURCE + ";)V";
    private static final String NESTED = "META-INF/jars/common.jar";

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();

    @BeforeEach
    void registerStandIns() {
        transformer.clearRedirectsForTesting();
        transformer.registerSyntheticClass(SOURCE, standIn(SOURCE, SOURCE_HELPER));
        transformer.registerSyntheticClass(SOURCE_HELPER, standIn(SOURCE_HELPER, null));
    }

    @AfterEach
    void reset() {
        transformer.clearRedirectsForTesting();
    }

    @Test
    @DisplayName("offline, the outer jar calls its bundled renderer with the renderer's own stand-in")
    void offlineEmbedUsesTheBundledCopy(@TempDir Path dir) throws Exception {
        Path client = clientJar(dir.resolve("client.jar"));

        SyntheticEmbedder.embedIntoJar(client, "client.jar", transformer, SyntheticLibraries.NONE);

        assertCallsTheBundledRenderer(entries(Files.readAllBytes(client)), NESTED);
    }

    @Test
    @DisplayName("an addon calling the outer jar's method takes the bundled copy that method names, so the call still links")
    void anAddonCallingTheOuterJarTakesItsBundledCopy(@TempDir Path dir) throws Exception {
        Path mods = Files.createDirectories(dir.resolve("mods"));
        Path client = clientJar(mods.resolve("client.jar"));
        SyntheticEmbedder.embedIntoJar(client, "client.jar", transformer, SyntheticLibraries.NONE);
        Path addon = jar(dir.resolve("addon.jar"), Map.of(ADDON + ".class", addonCaller()));

        SyntheticLibraries libraries = SyntheticLibraries.ofFolder(mods);
        SyntheticEmbedder.embedIntoJar(addon, "addon.jar", transformer, libraries);

        String hook = declared(entries(Files.readAllBytes(client)).get(MIXIN + ".class"), "hook");
        Map<String, byte[]> translated = entries(Files.readAllBytes(addon));
        assertEquals(List.of(MIXIN + ".hook" + hook), calls(translated.get(ADDON + ".class"), MIXIN),
                "the addon must call the method the outer jar declares, or the call fails with NoSuchMethodError");
        assertTrue(translated.keySet().stream().noneMatch(name -> name.endsWith("/" + SOURCE + ".class")),
                "the addon takes the copy inside the outer jar instead of embedding its own");
        assertFalse(libraries.isStale(addon), "the copy the addon takes is found inside the outer jar on the next launch");
        assertFalse(libraries.isStale(client), "the outer jar still takes the same bundled copy on the next launch");
    }

    @Test
    @DisplayName("translated again against an index that still lists its old translation, the jar takes its bundled copy after the old file is gone")
    void anOldTranslationDoesNotOwnTheBundledCopy(@TempDir Path dir) throws Exception {
        Path mods = Files.createDirectories(dir.resolve("mods"));
        Path old = clientJar(mods.resolve("client.jar"));
        SyntheticEmbedder.embedIntoJar(old, "client.jar", transformer, SyntheticLibraries.NONE);
        SyntheticLibraries libraries = SyntheticLibraries.ofFolder(mods);
        Files.delete(old);

        Path again = clientJar(dir.resolve("again.jar"));
        SyntheticEmbedder.embedIntoJar(again, "client.jar", transformer, libraries);

        assertCallsTheBundledRenderer(entries(Files.readAllBytes(again)), NESTED);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"Fabric", "Forge"})
    @DisplayName("a library installed on its own and also bundled: the outer jar calls the installed copy the loader keeps")
    void anInstalledLibraryWinsOverItsBundledCopy(String loader, @TempDir Path dir) throws Exception {
        Path mods = Files.createDirectories(dir.resolve("mods"));
        Path installed = mods.resolve("common.jar");
        Files.write(installed, translatedLibrary("common.jar"));
        Path client = loader.equals("Fabric") ? clientJar(dir.resolve("client.jar")) : forgeClientJar(dir.resolve("client.jar"));

        SyntheticEmbedder.embedIntoJar(client, "client.jar", transformer, SyntheticLibraries.ofFolder(mods));

        String render = declared(entries(Files.readAllBytes(installed)).get(RENDERER + ".class"), "render");
        Map<String, byte[]> translated = entries(Files.readAllBytes(client));
        assertEquals(List.of(RENDERER + ".render" + render), calls(translated.get(MIXIN + ".class"), RENDERER),
                "the loader keeps the installed library over the bundled one, so the call must name the installed copy");
        assertTrue(translated.keySet().stream().noneMatch(name -> name.endsWith("/" + SOURCE + ".class")),
                "the outer jar takes the installed copy instead of embedding its own");
        assertFalse(SyntheticLibraries.ofFolder(mods).isStale(client),
                "a jar is current against the folder it was translated against, so it is not translated again every launch");
    }

    @ParameterizedTest(name = "installed {0}")
    @ValueSource(strings = {"translated", "untranslated"})
    @DisplayName("a jar that took its bundled library's copy is translated again once, when that library is installed on its own")
    void installingTheBundledLibraryOnItsOwnRelinksOnce(String installedAs, @TempDir Path dir) throws Exception {
        Path mods = Files.createDirectories(dir.resolve("mods"));
        Path before = clientJar(dir.resolve("before.jar"));
        SyntheticEmbedder.embedIntoJar(before, "client.jar", transformer, SyntheticLibraries.ofFolder(mods));
        assertFalse(SyntheticLibraries.ofFolder(mods).isStale(before), "with nothing installed, the bundled copy is current");

        Files.write(mods.resolve("common.jar"), installedAs.equals("translated") ? translatedLibrary("common.jar")
                : zip(Map.of(RENDERER + ".class", renderer())));

        assertTrue(SyntheticLibraries.ofFolder(mods).isStale(before),
                "the loader now keeps the installed library, so the bundled copy the jar names never loads");
        Path after = clientJar(dir.resolve("after.jar"));
        SyntheticEmbedder.embedIntoJar(after, "client.jar", transformer, SyntheticLibraries.ofFolder(mods));
        assertFalse(SyntheticLibraries.ofFolder(mods).isStale(after), "the new translation is current, so it is made once");
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"the Forge library of a multi-loader jar", "not listed", "one of too many listed"})
    @DisplayName("a bundled jar Fabric would not load lends no copy, so the outer jar keeps its own as before")
    void aJarTheLoaderSkipsLendsNoCopy(String fixture, @TempDir Path dir) throws Exception {
        byte[] common = translatedLibrary("client.jar!/" + NESTED);
        Map<String, byte[]> outer = new LinkedHashMap<>(Map.of(MIXIN + ".class", caller()));
        switch (fixture) {
            case "the Forge library of a multi-loader jar" -> {
                outer.put("fabric.mod.json", fabricJson("client", ""));
                outer.put("META-INF/mods.toml", modsToml("client"));
                outer.put("META-INF/jarjar/common.jar", common);
                outer.put("META-INF/jarjar/metadata.json", jarJarMetadata("META-INF/jarjar/common.jar"));
            }
            case "not listed" -> {
                outer.put("fabric.mod.json", fabricJson("client", ""));
                outer.put(NESTED, common);
            }
            default -> {
                List<String> listed = new ArrayList<>(List.of(NESTED));
                for (int i = 0; i < BundledJars.MAX_BUNDLED_JARS; i++) listed.add("META-INF/jars/other-" + i + ".jar");
                outer.put("fabric.mod.json", fabricJson("client", jarsField(listed)));
                outer.put(NESTED, common);
            }
        }
        Path client = jar(dir.resolve("client.jar"), outer);

        SyntheticEmbedder.embedIntoJar(client, "client.jar", transformer, SyntheticLibraries.NONE);

        assertCallsItsOwnCopy(entries(Files.readAllBytes(client)), "client.jar");
    }

    @Test
    @DisplayName("bundled jars larger than the jar's unpack allowance lend no copy, so the outer jar keeps its own")
    void bundledJarsPastTheAllowanceLendNoCopy() throws Exception {
        byte[] common = translatedLibrary("client.jar!/" + NESTED + "!/" + NESTED);
        byte[] middle = zip(Map.of("fabric.mod.json", fabricJson("middle", jarsField(List.of(NESTED))),
                MIXIN + ".class", caller(), NESTED, common));

        byte[] embedded;
        try (ArchiveLimits.Scope small = ArchiveLimits.enter(new ArchiveLimits.Allowance(common.length - 1, false))) {
            embedded = SyntheticEmbedder.embedIntoJarBytes(middle, "client.jar!/" + NESTED, transformer).jarBytes();
        }

        assertCallsItsOwnCopy(entries(embedded), "client.jar!/" + NESTED);
    }

    @Test
    @DisplayName("an extracted mod, as the Fabric and Forge runtimes embed it, uses the bundled copy too")
    void extractedEmbedUsesTheBundledCopy(@TempDir Path dir) throws Exception {
        Path mod = Files.createDirectories(dir.resolve("client"));
        write(mod, "fabric.mod.json", fabricJson("client", jarsField(List.of(NESTED))));
        write(mod, MIXIN + ".class", caller());
        write(mod, NESTED, translatedLibrary("client.jar!/" + NESTED));

        SyntheticEmbedder.embed(mod, "client.jar", transformer);

        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (var files = Files.walk(mod)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                entries.put(mod.relativize(file).toString().replace('\\', '/'), Files.readAllBytes(file));
            }
        }
        assertCallsTheBundledRenderer(entries, NESTED);
    }

    @ParameterizedTest(name = "host {0}")
    @ValueSource(strings = {"26.1", "1.21.1"})
    @DisplayName("the Fabric runtime translates the bundled library before the mod, so the mod's call names the library's copy")
    void fabricRuntimeTranslatesTheBundledJarFirst(String host, @TempDir Path dir) throws Exception {
        byte[] common = zip(Map.of("fabric.mod.json", fabricJson("common", ""), RENDERER + ".class", renderer()));
        Path client = jar(dir.resolve("client-fabric.jar"), Map.of(
                "fabric.mod.json", fabricJson("client", jarsField(List.of(NESTED))),
                MIXIN + ".class", caller(), NESTED, common));

        // A 26.1 and newer host translates bundled jars while it remaps names; an older one while it packs the jar.
        Path translated = new FabricModTransformer(host).transformMod(client, Files.createDirectories(dir.resolve("out")),
                SyntheticLibraries.NONE);

        assertCallsTheBundledRenderer(entries(Files.readAllBytes(translated)), NESTED);
    }

    @Test
    @DisplayName("the Forge runtime translates a jar-in-jar library before the mod, so the mod's call names the library's copy")
    void forgeRuntimeTranslatesTheBundledJarFirst(@TempDir Path dir) throws Exception {
        String nested = "META-INF/jarjar/common.jar";
        byte[] common = zip(Map.of("META-INF/mods.toml", modsToml("common"), RENDERER + ".class", renderer()));
        Path client = jar(dir.resolve("client-forge.jar"), Map.of(
                "META-INF/mods.toml", modsToml("client"), "META-INF/jarjar/metadata.json", jarJarMetadata(nested),
                MIXIN + ".class", caller(), nested, common));

        Path translated = new ForgeModTransformer("26.1").transformMod(client, Files.createDirectories(dir.resolve("out")),
                SyntheticLibraries.NONE);

        assertCallsTheBundledRenderer(entries(Files.readAllBytes(translated)), nested);
    }

    @Test
    @DisplayName("a bundled jar held in memory, as the CLI and AOT rewrite one, uses the copy of a jar it bundles")
    void inMemoryEmbedUsesTheBundledCopy() throws Exception {
        byte[] common = translatedLibrary("client.jar!/" + NESTED + "!/" + NESTED);
        byte[] middle = zip(Map.of("fabric.mod.json", fabricJson("middle", jarsField(List.of(NESTED))),
                MIXIN + ".class", caller(), NESTED, common));

        byte[] embedded = SyntheticEmbedder.embedIntoJarBytes(middle, "client.jar!/" + NESTED, transformer).jarBytes();

        assertCallsTheBundledRenderer(entries(embedded), NESTED);
    }

    @Test
    @DisplayName("a jar that bundles no library keeps its own copy, as before")
    void withoutABundledLibraryTheJarKeepsItsOwnCopy(@TempDir Path dir) throws Exception {
        Path client = jar(dir.resolve("client.jar"), Map.of(MIXIN + ".class", caller()));

        int embedded = SyntheticEmbedder.embedIntoJar(client, "client.jar", transformer, SyntheticLibraries.NONE);

        assertEquals(2, embedded, "the stand-in and the helper it links to are embedded");
        assertCallsItsOwnCopy(entries(Files.readAllBytes(client)), "client.jar");
    }

    /** The outer classes name the bundled jar's copy, embed none of their own, and list it only as bundled. */
    private static void assertCallsTheBundledRenderer(Map<String, byte[]> outer, String nested) throws IOException {
        Map<String, byte[]> common = entries(outer.get(nested));
        String declared = declared(common.get(RENDERER + ".class"), "render");
        assertNotNull(declared, "the bundled renderer still declares render");
        assertNotEquals(RENDER, declared, "the bundled renderer names its own embedded copy");
        assertEquals(List.of(RENDERER + ".render" + declared), calls(outer.get(MIXIN + ".class"), RENDERER),
                "the outer jar must call the method the bundled jar declares, or the call fails with NoSuchMethodError");
        assertTrue(outer.keySet().stream().noneMatch(name -> name.endsWith("/" + SOURCE + ".class")
                        || name.endsWith("/" + SOURCE_HELPER + ".class")),
                "the outer jar takes the bundled copy and its helper instead of embedding them");
        String copy = declared.substring(2, declared.indexOf(';'));
        String links = new String(outer.get(SyntheticLibraries.LINKS_ENTRY), StandardCharsets.UTF_8);
        assertTrue(links.lines().allMatch(line -> line.startsWith(SyntheticLibraries.BUNDLED)),
                "a copy inside the jar travels with it, so the cache has no outside link to check: " + links);
        assertTrue(links.lines().anyMatch(line -> line.equals(SyntheticLibraries.BUNDLED + copy)),
                "the bundled copy is listed, so an addon calling this jar can take it: " + links);
    }

    /** The outer classes call the bundled renderer with the copy the outer jar embedded under its own key. */
    private static void assertCallsItsOwnCopy(Map<String, byte[]> outer, String key) {
        String own = SyntheticEmbedder.embeddedBase(key) + SOURCE;
        assertEquals(List.of(RENDERER + ".render(L" + own + ";)V"), calls(outer.get(MIXIN + ".class"), RENDERER));
        assertTrue(outer.containsKey(own + ".class"), "the outer jar embeds its own copy");
    }

    /** The client jar: a Fabric mod whose hook calls the renderer in the translated library it bundles. */
    private Path clientJar(Path path) throws IOException {
        return jar(path, Map.of("fabric.mod.json", fabricJson("client", jarsField(List.of(NESTED))),
                MIXIN + ".class", caller(), NESTED, translatedLibrary("client.jar!/" + NESTED)));
    }

    /** The same client as a Forge mod, bundling the library through jar-in-jar. */
    private Path forgeClientJar(Path path) throws IOException {
        String nested = "META-INF/jarjar/common.jar";
        return jar(path, Map.of("META-INF/mods.toml", modsToml("client"), "META-INF/jarjar/metadata.json", jarJarMetadata(nested),
                MIXIN + ".class", caller(), nested, translatedLibrary("client.jar!/" + nested)));
    }

    private static String jarsField(List<String> files) {
        StringBuilder field = new StringBuilder(",\"jars\":[");
        for (int i = 0; i < files.size(); i++) {
            field.append(i == 0 ? "" : ",").append("{\"file\":\"").append(files.get(i)).append("\"}");
        }
        return field.append(']').toString();
    }

    private static byte[] jarJarMetadata(String path) {
        return ("{\"jars\":[{\"identifier\":{\"group\":\"fixture\",\"artifact\":\"common\"},"
                + "\"version\":{\"range\":\"[1.0,)\",\"artifactVersion\":\"1.0\"},\"path\":\"" + path
                + "\",\"isObfuscated\":false}]}").getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] fabricJson(String id, String more) {
        return ("{\"schemaVersion\":1,\"id\":\"" + id + "\",\"version\":\"1.0\",\"depends\":{\"minecraft\":\"1.20.1\"}"
                + more + "}").getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] modsToml(String id) {
        return ("modLoader=\"javafml\"\nloaderVersion=\"[1,)\"\nlicense=\"MIT\"\n[[mods]]\nmodId=\"" + id
                + "\"\nversion=\"1.0\"\n[[dependencies." + id + "]]\nmodId=\"minecraft\"\nversionRange=\"[1.20.1]\"\n")
                .getBytes(StandardCharsets.UTF_8);
    }

    /** The library as its own translation left it: the renderer names its copy, which the jar holds under its key. */
    private byte[] translatedLibrary(String key) throws IOException {
        byte[] library = zip(Map.of(RENDERER + ".class", renderer()));
        return SyntheticEmbedder.embedIntoJarBytes(library, key, transformer).jarBytes();
    }

    /** {@code public class HighlightRenderer { public static void render(LegacyBufferSource source) {} }} */
    private static byte[] renderer() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC, RENDERER, null, "java/lang/Object", null);
        MethodVisitor render = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "render", RENDER, null, null);
        render.visitCode();
        render.visitInsn(RETURN);
        render.visitMaxs(0, 0);
        render.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** {@code static void draw(LegacyBufferSource source) { LevelRendererHook.hook(source); }} */
    private static byte[] addonCaller() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC, ADDON, null, "java/lang/Object", null);
        MethodVisitor draw = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "draw", RENDER, null, null);
        draw.visitCode();
        draw.visitVarInsn(ALOAD, 0);
        draw.visitMethodInsn(INVOKESTATIC, MIXIN, "hook", RENDER, false);
        draw.visitInsn(RETURN);
        draw.visitMaxs(0, 0);
        draw.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** {@code static void hook(LegacyBufferSource source) { HighlightRenderer.render(source); }} */
    private static byte[] caller() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC, MIXIN, null, "java/lang/Object", null);
        MethodVisitor hook = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "hook", RENDER, null, null);
        hook.visitCode();
        hook.visitVarInsn(ALOAD, 0);
        hook.visitMethodInsn(INVOKESTATIC, RENDERER, "render", RENDER, false);
        hook.visitInsn(RETURN);
        hook.visitMaxs(0, 0);
        hook.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** A stand-in class, optionally holding a static field of another stand-in. */
    private static byte[] standIn(String name, String linked) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, name, null, "java/lang/Object", null);
        if (linked != null) cw.visitField(ACC_PUBLIC | ACC_STATIC, "helper", "L" + linked + ";", null, null).visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static String declared(byte[] classBytes, String name) {
        ClassNode node = new ClassNode();
        new ClassReader(classBytes).accept(node, 0);
        return node.methods.stream().filter(m -> m.name.equals(name)).map(m -> m.desc).findFirst().orElse(null);
    }

    private static List<String> calls(byte[] classBytes, String owner) {
        ClassNode node = new ClassNode();
        new ClassReader(classBytes).accept(node, 0);
        List<String> calls = new ArrayList<>();
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call && call.owner.equals(owner)) calls.add(call.owner + "." + call.name + call.desc);
            }
        }
        return calls;
    }

    private static byte[] zip(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (JarOutputStream out = new JarOutputStream(bytes)) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                out.putNextEntry(new JarEntry(entry.getKey()));
                out.write(entry.getValue());
                out.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    private static Path jar(Path path, Map<String, byte[]> entries) throws IOException {
        Files.write(path, zip(entries));
        return path;
    }

    private static void write(Path root, String entry, byte[] bytes) throws IOException {
        Path file = root.resolve(entry);
        Files.createDirectories(file.getParent());
        Files.write(file, bytes);
    }

    private static Map<String, byte[]> entries(byte[] jar) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipInputStream in = new ZipInputStream(new java.io.ByteArrayInputStream(jar))) {
            for (ZipEntry entry; (entry = in.getNextEntry()) != null; ) {
                if (!entry.isDirectory()) entries.put(entry.getName(), in.readAllBytes());
            }
        }
        return entries;
    }
}
