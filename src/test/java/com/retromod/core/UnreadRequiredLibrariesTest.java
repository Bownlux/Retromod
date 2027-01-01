/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A translation names the required library mods it had no copy of, and goes stale once one is indexed. */
class UnreadRequiredLibrariesTest {

    private static final String HOST = "1.20.1";

    @TempDir
    Path dir;

    @BeforeEach
    @AfterEach
    void clean() {
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("a mod translated without the library mod it requires is stale once that library is indexed, and not before")
    void staleOnceTheRequiredLibraryIsIndexed() throws IOException {
        Path addon = forgeMod("addon.jar", "addon", List.of("corelib"), Map.of());
        Path corelib = forgeMod("corelib.jar", "corelib", List.of(), Map.of());
        Path other = forgeMod("other.jar", "other", List.of(), Map.of());

        Path translated = translate(addon, "first", index(other));

        assertEquals("unread corelib\n", links(translated), "the translation names the library it had no copy of");
        assertFalse(index(other).isStale(translated), "an unrelated mod changes nothing");
        assertFalse(index(other).requiredLibraryArrived(translated));
        assertTrue(index(other, corelib).isStale(translated), "the required library arrived");
        assertTrue(index(other, corelib).requiredLibraryArrived(translated));

        // Translated again with the library indexed, the jar names nothing unread, so it stays current.
        Path again = translate(addon, "again", index(other, corelib));
        assertNull(links(again), "nothing was unread");
        assertFalse(index(other, corelib).isStale(again), "no loop: the library the jar now read is there");
    }

    @Test
    @DisplayName("the rewrite mode's transform cache translates a mod again once the library mod it requires is indexed, then reuses it")
    void transformCacheTranslatesAgainOnceTheLibraryArrives() throws IOException {
        Path addon = forgeMod("addon.jar", "addon", List.of("corelib"), Map.of());
        Path corelib = forgeMod("corelib.jar", "corelib", List.of(), Map.of());
        Path first = translate(addon, "mods", index());
        assertEquals("unread corelib\n", links(first));

        assertReused(first, () -> translate(addon, "mods", index()), "the library is still absent");

        Path withLibrary = translate(addon, "mods", index(corelib));
        assertEquals(first, withLibrary);
        assertNull(links(withLibrary), "translated again, it read the library");
        assertReused(withLibrary, () -> translate(addon, "mods", index(corelib)), "no loop");
    }

    @Test
    @DisplayName("a library the index holds but that lacks the classes the mod needs is not named, so the mod is not translated again")
    void indexedLibraryIsNotUnreadEvenWhenItLacksTheClass() throws IOException {
        Path addon = forgeMod("addon.jar", "addon", List.of("corelib"), Map.of());
        // Another version of the library, without any of the classes the addon was built against.
        Path corelib = forgeMod("corelib.jar", "corelib", List.of(), Map.of());

        Path translated = translate(addon, "out", index(corelib));

        assertNull(links(translated));
        assertFalse(index(corelib).isStale(translated));
    }

    @Test
    @DisplayName("a jar that ships a link file keeps none of its unread lines: each translation writes its own")
    void shippedUnreadLinesAreReplaced() throws IOException {
        // A jar translated before, or one that ships the file: it names corelib, which is indexed now, and a mod it does not require.
        Path addon = forgeMod("addon.jar", "addon", List.of("corelib", "cfg"),
                Map.of(SyntheticLibraries.LINKS_ENTRY, "unread corelib\nunread gone\n"));
        Path corelib = forgeMod("corelib.jar", "corelib", List.of(), Map.of());

        Path translated = translate(addon, "out", index(corelib));

        assertEquals("unread cfg\n", links(translated), "only what this translation lacked");
        assertFalse(index(corelib).isStale(translated), "no loop on a shipped list");
    }

    @Test
    @DisplayName("the unread lines are rewritten and every other link line is kept as it was")
    void otherLinkLinesAreKept() {
        byte[] links = "com/retromod/embedded/core/Material\ncrosses com/retromod/embedded/tools/Material\nunread old\n"
                .getBytes(StandardCharsets.UTF_8);

        assertEquals("com/retromod/embedded/core/Material\ncrosses com/retromod/embedded/tools/Material\nunread a\nunread b\n",
                text(SyntheticLibraries.withUnread(links, Set.of("b", "a"))));
        assertEquals("com/retromod/embedded/core/Material\ncrosses com/retromod/embedded/tools/Material\n",
                text(SyntheticLibraries.withUnread(links, Set.of())));
        assertNull(SyntheticLibraries.withUnread("unread old\n".getBytes(StandardCharsets.UTF_8), Set.of()),
                "a file left empty is removed");
        byte[] none = "com/retromod/embedded/core/Material\n".getBytes(StandardCharsets.UTF_8);
        assertSame(none, SyntheticLibraries.withUnread(none, Set.of()), "a jar that names none and had none is left alone");
    }

    @Test
    @DisplayName("an id with a line break is never written, so it cannot read back as more unread libraries")
    void idWithALineBreakIsNotWritten() {
        assertEquals("unread corelib\n",
                text(SyntheticLibraries.withUnread(null, Set.of("x\nunread y", "corelib", "a b"))));
    }

    @Test
    @DisplayName("a jar whose link file names a library the index holds is stale even with no stand-in links")
    void unreadLineAloneMakesAJarStale() throws IOException {
        Path jar = writeJar("translated.jar", Map.of("fabric.mod.json", "{\"id\": \"addon\"}",
                SyntheticLibraries.LINKS_ENTRY, "unread corelib\nunread cfg\n"));
        Path corelib = forgeMod("corelib.jar", "corelib", List.of(), Map.of());

        assertEquals(Set.of("corelib", "cfg"), SyntheticLibraries.unreadLibraries(jar));
        assertFalse(SyntheticLibraries.create().isStale(jar), "nothing indexed");
        assertTrue(index(corelib).isStale(jar));
        assertFalse(SyntheticLibraries.NONE.requiredLibraryArrived(jar), "a path that indexes nothing never relinks");
    }

    private Path translate(Path source, String folder, SyntheticLibraries libraries) throws IOException {
        Path out = Files.createDirectories(dir.resolve(folder));
        Path translated = new ForgeModTransformer(HOST).transformMod(source, out, libraries);
        assertTrue(translated != null && Files.isRegularFile(translated), source.getFileName() + " translates");
        return translated;
    }

    /** Asserts {@code translation} hands back the cached {@code output} without writing it again. */
    private static void assertReused(Path output, Translation translation, String message) throws IOException {
        // An old timestamp survives only if the file is not written again.
        FileTime old = FileTime.fromMillis(0);
        Files.setLastModifiedTime(output, old);
        assertEquals(output, translation.run(), message);
        assertEquals(old, Files.getLastModifiedTime(output), message + ": the cached output is reused");
    }

    @FunctionalInterface
    private interface Translation {
        Path run() throws IOException;
    }

    private static SyntheticLibraries index(Path... jars) {
        SyntheticLibraries index = SyntheticLibraries.create();
        for (Path jar : jars) index.add(jar);
        return index;
    }

    /** The jar's link file, or null when it has none. */
    private static String links(Path jar) throws IOException {
        try (JarFile file = new JarFile(jar.toFile())) {
            JarEntry entry = file.getJarEntry(SyntheticLibraries.LINKS_ENTRY);
            if (entry == null) return null;
            try (var in = file.getInputStream(entry)) {
                return new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
        }
    }

    private static String text(byte[] bytes) {
        return new String(bytes, StandardCharsets.UTF_8);
    }

    /** A Forge mod built for 1.19.2 that requires {@code libraries}, with one class and {@code extra} entries. */
    private Path forgeMod(String name, String modId, List<String> libraries, Map<String, String> extra)
            throws IOException {
        StringBuilder toml = new StringBuilder("modLoader=\"javafml\"\nloaderVersion=\"[40,)\"\nlicense=\"MIT\"\n"
                + "[[mods]]\nmodId=\"" + modId + "\"\nversion=\"1.0.0\"\n"
                + "[[dependencies." + modId + "]]\nmodId=\"minecraft\"\nmandatory=true\nversionRange=\"[1.19.2,1.20)\"\n");
        for (String library : libraries) {
            toml.append("[[dependencies.").append(modId).append("]]\nmodId=\"").append(library)
                    .append("\"\nmandatory=true\nversionRange=\"[1,)\"\n");
        }
        Map<String, Object> entries = new LinkedHashMap<>();
        entries.put("META-INF/mods.toml", toml.toString());
        entries.put(modId + "/Main.class", plainClass(modId + "/Main"));
        entries.putAll(extra);
        return writeJar(name, entries);
    }

    private static byte[] plainClass(String name) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, name, null, "java/lang/Object", null);
        writer.visitEnd();
        return writer.toByteArray();
    }

    /** A jar holding {@code entries}, each a text or the bytes of a class. */
    private Path writeJar(String name, Map<String, ?> entries) throws IOException {
        Path jar = dir.resolve(name);
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            for (Map.Entry<String, ?> entry : entries.entrySet()) {
                out.putNextEntry(new JarEntry(entry.getKey()));
                out.write(entry.getValue() instanceof byte[] bytes ? bytes
                        : ((String) entry.getValue()).getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
        return jar;
    }
}
