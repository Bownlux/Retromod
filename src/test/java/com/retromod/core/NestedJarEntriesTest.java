/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A bundled jar that lists an entry more than once, as SkyBlocker's Dandelion does, keeps the copy the loader reads. */
class NestedJarEntriesTest {

    private static final byte[] DANDELION = "{\"id\":\"dandelion\"}".getBytes(StandardCharsets.UTF_8);
    private static final byte[] NINE_PATCH = "{\"id\":\"libninepatch\"}".getBytes(StandardCharsets.UTF_8);

    @TempDir
    Path tmp;

    @Test
    @DisplayName("Dandelion's shape: its own fabric.mod.json listed twice and LibNinePatch's once")
    void dandelionShapeKeepsItsOwnMetadata() throws IOException {
        RepeatedEntryZip zip = new RepeatedEntryZip();
        int own = zip.local("fabric.mod.json", DANDELION);
        zip.local("net/azureaaron/dandelion/Api.class", new byte[] {(byte) 0xCA, (byte) 0xFE});
        zip.local("fabric.mod.json", NINE_PATCH);
        zip.local("LICENSE", "MPL".getBytes(StandardCharsets.UTF_8));
        zip.local("LICENSE", "LGPL".getBytes(StandardCharsets.UTF_8));
        zip.repeatRecord(own);

        byte[] single = NestedJarEntries.withSingleEntries(zip.bytes(), "skyblocker.jar!/META-INF/jars/dandelion.jar");

        Map<String, List<byte[]>> entries = streamed(single);
        assertEquals(List.of("fabric.mod.json", "net/azureaaron/dandelion/Api.class", "LICENSE"),
                new ArrayList<>(entries.keySet()), "each name once, in first-record order");
        assertArrayEquals(DANDELION, entries.get("fabric.mod.json").get(0),
                "Fabric streams the first copy, and the last record names the same one");
        assertEquals("LGPL", new String(entries.get("LICENSE").get(0), StandardCharsets.UTF_8),
                "a plain resource keeps the copy the loader's file system reads, the last record");
        RetromodTransformer.readJarClassBytes(single, RetromodTransformer.NestedArchiveBudget.defaults());
    }

    @Test
    @DisplayName("a jar that repeats nothing comes back as the same bytes")
    void cleanJarIsUnchanged() throws IOException {
        RepeatedEntryZip zip = new RepeatedEntryZip();
        zip.local("fabric.mod.json", DANDELION);
        byte[] bytes = zip.bytes();
        assertSame(bytes, NestedJarEntries.withSingleEntries(bytes, "clean.jar"));
    }

    @Test
    @DisplayName("two different classes under one name are still refused")
    void differentClassCopiesAreRefused() throws IOException {
        RepeatedEntryZip zip = new RepeatedEntryZip();
        zip.local("a/B.class", new byte[] {1});
        zip.local("a/B.class", new byte[] {2});
        IOException failure = assertThrows(IOException.class,
                () -> NestedJarEntries.withSingleEntries(zip.bytes(), "outer.jar!/inner.jar"));
        assertTrue(failure.getMessage().contains("duplicate nested JAR entry: outer.jar!/inner.jar!/a/B.class"));
    }

    @Test
    @DisplayName("metadata whose streamed copy differs from the last record is refused")
    void disagreeingMetadataIsRefused() throws IOException {
        RepeatedEntryZip zip = new RepeatedEntryZip();
        zip.local("fabric.mod.json", NINE_PATCH);
        zip.local("fabric.mod.json", DANDELION);
        assertThrows(IOException.class, () -> NestedJarEntries.withSingleEntries(zip.bytes(), "inner.jar"));
    }

    @Test
    @DisplayName("a bundled jar file is rewritten in place, as the runtime loops hold it on disk")
    void fileIsRewrittenInPlace() throws IOException {
        RepeatedEntryZip zip = new RepeatedEntryZip();
        int own = zip.local("fabric.mod.json", DANDELION);
        zip.repeatRecord(own);
        Path jar = Files.write(tmp.resolve("dandelion.jar"), zip.bytes());

        NestedJarEntries.withSingleEntries(jar, "dandelion.jar");

        assertEquals(List.of("fabric.mod.json"), new ArrayList<>(streamed(Files.readAllBytes(jar)).keySet()));
        assertTrue(!NestedJarEntries.repeatsEntries(Files.readAllBytes(jar)));
    }

    private static Map<String, List<byte[]>> streamed(byte[] jar) throws IOException {
        Map<String, List<byte[]>> entries = new LinkedHashMap<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(jar))) {
            for (ZipEntry entry; (entry = in.getNextEntry()) != null; ) {
                entries.computeIfAbsent(entry.getName(), name -> new ArrayList<>()).add(in.readAllBytes());
            }
        }
        return entries;
    }
}
