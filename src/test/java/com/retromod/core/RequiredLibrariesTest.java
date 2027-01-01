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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Which library mods a link check may read for the jar being translated, and which it names as unread. */
class RequiredLibrariesTest {

    private static final String LIBRARY_CLASS = "lib/Base";

    private RetromodTransformer transformer;

    @TempDir
    Path dir;

    @BeforeEach
    void freshTransformer() throws Exception {
        Constructor<RetromodTransformer> constructor = RetromodTransformer.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        transformer = constructor.newInstance();
    }

    @AfterEach
    void endMod() {
        transformer.clearLinkedLibraries();
        transformer.setModSourceVersion(null);
    }

    @Test
    @DisplayName("a required library the jar bundles is not named as unread, as Xaero's Minimap bundles Xaero's lib")
    void bundledLibraryIsNotUnread() throws Exception {
        SyntheticLibraries index = index(library("unrelated"));
        Path bundles = write("addon.jar", modJar("{\"id\": \"addon\", \"depends\": {\"corelib\": \"*\", \"cfg\": \"*\"}}",
                Map.of("META-INF/jars/corelib.jar", jar(Map.of("fabric.mod.json", "{\"id\": \"corelib\"}")))));
        Path bundlesNothing = write("plain.jar", modJar("{\"id\": \"addon\", \"depends\": {\"corelib\": \"*\", \"cfg\": \"*\"}}",
                Map.of()));

        assertEquals(List.of("cfg"), RequiredLibraries.of(index, bundles).missing());
        assertEquals(List.of("corelib", "cfg"), RequiredLibraries.of(index, bundlesNothing).missing());
    }

    @Test
    @DisplayName("a background pass and a cleared mod read no library, and the shared mod's come back when the scope closes")
    void backgroundPassAndClearedLibrariesReadNothing() throws Exception {
        transformer.setModSourceJar(write("addon.jar", modJar("{\"id\": \"addon\", \"depends\": {\"corelib\": \"*\"}}", Map.of())));
        transformer.setLinkedLibraries(index(library("corelib")));
        assertEquals("corelib", transformer.requiredLibraries().modShipping(LIBRARY_CLASS));

        try (var scope = transformer.pushThreadModContext(RetromodTransformer.ModContext.of("26.1.2", null))) {
            assertNull(transformer.requiredLibraries().modShipping(LIBRARY_CLASS), "a background pass's own mod has no libraries");
            assertEquals(List.of(), transformer.requiredLibraries().missing());
        }
        assertEquals("corelib", transformer.requiredLibraries().modShipping(LIBRARY_CLASS));

        transformer.clearLinkedLibraries();
        assertNull(transformer.requiredLibraries().modShipping(LIBRARY_CLASS), "the next mod starts with none");
    }

    @Test
    @DisplayName("a bundled jar is checked against the libraries its own metadata requires, on disk or in memory")
    void nestedJarUsesItsOwnRequirements() throws Exception {
        // The outer mod requires corelib and cfg; the library it bundles requires only nestedlib.
        byte[] nested = jar(Map.of("fabric.mod.json", "{\"id\": \"bundled\", \"depends\": {\"nestedlib\": \"*\"}}"));
        Path nestedOnDisk = write("bundled.jar", nested);
        transformer.setModSourceJar(write("addon.jar", modJar("{\"id\": \"addon\", \"depends\": {\"corelib\": \"*\", \"cfg\": \"*\"}}",
                Map.of("META-INF/jars/bundled.jar", nested))));
        SyntheticLibraries index = index(library("corelib"));
        transformer.setLinkedLibraries(index);
        assertEquals(List.of("cfg"), transformer.requiredLibraries().missing());

        // The CLI and AOT open the scope while the outer mod's libraries are linked.
        try (var scope = transformer.requireLibrariesOfNestedJar(nested)) {
            assertNull(transformer.requiredLibraries().modShipping(LIBRARY_CLASS), "the bundled jar does not require corelib");
            assertEquals(List.of("nestedlib"), transformer.requiredLibraries().missing());
        }
        assertEquals("corelib", transformer.requiredLibraries().modShipping(LIBRARY_CLASS), "the outer mod's come back");

        // Fabric and Forge open it after the outer class pass cleared them, and the nested class pass links them again.
        transformer.clearLinkedLibraries();
        try (var scope = transformer.requireLibrariesOfNestedJar(nestedOnDisk)) {
            transformer.setLinkedLibraries(index);
            assertNull(transformer.requiredLibraries().modShipping(LIBRARY_CLASS));
            assertEquals(List.of("nestedlib"), transformer.requiredLibraries().missing());
            transformer.clearLinkedLibraries();
        }
        transformer.setLinkedLibraries(index);
        assertEquals(List.of("cfg"), transformer.requiredLibraries().missing(), "outside the scope the mod's jar counts again");
    }

    @Test
    @DisplayName("the required library mods with no indexed copy are recorded for the mod, its bundled jars' included, until the next mod")
    void unreadLibrariesAreRecordedPerMod() throws Exception {
        byte[] nested = jar(Map.of("fabric.mod.json", "{\"id\": \"bundled\", \"depends\": {\"nestedlib\": \"*\", \"corelib\": \"*\"}}"));
        transformer.setModSourceJar(write("addon.jar", modJar("{\"id\": \"addon\", \"depends\": {\"corelib\": \"*\", \"cfg\": \"*\"}}",
                Map.of())));
        transformer.setLinkedLibraries(index(library("corelib")));
        try (var scope = transformer.requireLibrariesOfNestedJar(nested)) {
            assertEquals(List.of("nestedlib"), transformer.requiredLibraries().missing());
        }
        transformer.clearLinkedLibraries();

        assertEquals(List.of("cfg", "nestedlib"), List.copyOf(transformer.unreadRequiredLibraries()),
                "the record outlives the class pass, because the jar is written after it");

        transformer.setModSourceJar(write("next.jar", modJar("{\"id\": \"next\", \"depends\": {\"cfg\": \"*\"}}", Map.of())));
        assertEquals(List.of(), List.copyOf(transformer.unreadRequiredLibraries()), "the next mod starts with none");
        transformer.setLinkedLibraries(SyntheticLibraries.NONE);
        assertEquals(List.of(), List.copyOf(transformer.unreadRequiredLibraries()),
                "a path that indexes nothing reads no library and names none as unread");
    }

    @Test
    @DisplayName("a bundled jar that requires its outer mod or a jar bundled beside it names neither as unread")
    void bundledJarFindsItsOuterModAndSiblings() throws Exception {
        // A Forge jar "outer" bundles "inner", which requires outer, its sibling and cfg, and "sibling".
        byte[] inner = jar(Map.of("META-INF/mods.toml", toml("inner", "outer", "sibling", "cfg")));
        Map<String, byte[]> bundled = new LinkedHashMap<>();
        bundled.put("META-INF/jarjar/inner.jar", inner);
        bundled.put("META-INF/jarjar/sibling.jar", jar(Map.of("META-INF/mods.toml", toml("sibling"))));
        Map<String, Object> outer = new LinkedHashMap<>(bundled);
        outer.put("META-INF/mods.toml", toml("outer"));
        transformer.setModSourceJar(write("outer.jar", jar(outer)));
        transformer.setLinkedLibraries(index(library("unrelated")));

        try (var scope = transformer.requireLibrariesOfNestedJar(inner)) {
            assertEquals(List.of("cfg"), transformer.requiredLibraries().missing());
        }
        try (var scope = transformer.requireLibrariesOfNestedJar(write("inner.jar", inner))) {
            assertEquals(List.of("cfg"), transformer.requiredLibraries().missing(), "on disk as in memory");
        }
        assertEquals(List.of("cfg"), List.copyOf(transformer.unreadRequiredLibraries()),
                "only the library nothing in the outer jar provides is recorded");
    }

    @Test
    @DisplayName("a bundled jar whose requirements cannot be worked out leaves the mod's own in place")
    void failedNestedScopeLeavesNoState() throws Exception {
        transformer.setModSourceJar(write("addon.jar", modJar("{\"id\": \"addon\", \"depends\": {\"cfg\": \"*\"}}", Map.of())));
        SyntheticLibraries index = index(library("corelib"));
        transformer.setLinkedLibraries(index);
        java.lang.reflect.Method scope = RetromodTransformer.class.getDeclaredMethod("requireLibrariesOf",
                java.util.function.Function.class);
        scope.setAccessible(true);
        java.util.function.Function<SyntheticLibraries, RequiredLibraries> unreadable = libraries -> {
            throw new IllegalStateException("the bundled jar cannot be read");
        };

        var failure = assertThrows(java.lang.reflect.InvocationTargetException.class,
                () -> scope.invoke(transformer, unreadable));

        assertInstanceOf(IllegalStateException.class, failure.getCause());
        transformer.setLinkedLibraries(index);
        assertEquals(List.of("cfg"), transformer.requiredLibraries().missing(),
                "the next class pass reads the mod's own requirements, not the failed bundled jar's");
    }

    /** A Forge mods.toml for {@code modId}, requiring each of {@code required}. */
    private static String toml(String modId, String... required) {
        StringBuilder toml = new StringBuilder("modLoader=\"javafml\"\n[[mods]]\nmodId=\"" + modId + "\"\n");
        for (String library : required) {
            toml.append("[[dependencies.").append(modId).append("]]\nmodId=\"").append(library)
                    .append("\"\nmandatory=true\n");
        }
        return toml.toString();
    }

    /** An index holding {@code jars}. */
    private static SyntheticLibraries index(Path... jars) {
        SyntheticLibraries index = SyntheticLibraries.create();
        for (Path jar : jars) index.add(jar);
        return index;
    }

    /** A library mod's jar on disk: its fabric.mod.json naming {@code modId}, and lib/Base. */
    private Path library(String modId) throws IOException {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, LIBRARY_CLASS, null, "java/lang/Object", null);
        writer.visitEnd();
        Map<String, Object> entries = new LinkedHashMap<>();
        entries.put("fabric.mod.json", "{\"id\": \"" + modId + "\"}");
        entries.put(LIBRARY_CLASS + ".class", writer.toByteArray());
        return write(modId + ".jar", jar(entries));
    }

    /** A mod's jar: its fabric.mod.json, and {@code bundled} jars by entry name. */
    private static byte[] modJar(String fabricModJson, Map<String, byte[]> bundled) throws IOException {
        Map<String, Object> entries = new LinkedHashMap<>();
        entries.put("fabric.mod.json", fabricModJson);
        entries.putAll(bundled);
        return jar(entries);
    }

    private Path write(String name, byte[] bytes) throws IOException {
        return Files.write(dir.resolve(name), bytes);
    }

    /** A jar in memory holding {@code entries}, each a text or bytes. */
    private static byte[] jar(Map<String, ?> entries) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (Map.Entry<String, ?> entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue() instanceof byte[] data ? data
                        : ((String) entry.getValue()).getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }
}
