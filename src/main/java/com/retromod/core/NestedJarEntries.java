/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import com.retromod.inplace.WorkFolder;
import com.retromod.util.RetromodLog;
import com.retromod.util.ZipSecurity;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** Gives a bundled jar one copy of each entry, the copy the loader reads, before a nested-jar pass reads it. */
public final class NestedJarEntries {

    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger("Retromod");

    // The files a loader reads from a bundled jar by streaming it, which takes the first copy.
    private static final Set<String> STREAMED_METADATA = Set.of(
            "fabric.mod.json", "quilt.mod.json", "META-INF/mods.toml", "META-INF/neoforge.mods.toml");
    private static final int END_RECORD = 0x06054b50;
    private static final int DIRECTORY_RECORD = 0x02014b50;
    private static final int END_RECORD_SIZE = 22;
    private static final int MAX_COMMENT = 0xFFFF;
    private static final long MAX_OUTPUT = ZipSecurity.DEFAULT_MAX_ENTRY_SIZE;

    private NestedJarEntries() {}

    /** The bundled jar with each repeated entry kept once; the same array when nothing repeats. */
    public static byte[] withSingleEntries(byte[] jar, String archiveKey) throws IOException {
        if (!repeatsEntries(jar)) return jar;
        Path staged = WorkFolder.createTempFile("retromod-nested-entries-", ".jar");
        try {
            Files.write(staged, jar);
            return singleEntries(staged, archiveKey);
        } finally {
            Files.deleteIfExists(staged);
        }
    }

    /** Rewrites the bundled jar file in place when an entry repeats. */
    public static void withSingleEntries(Path jar, String archiveKey) throws IOException {
        if (Files.size(jar) > MAX_OUTPUT || !repeatsEntries(Files.readAllBytes(jar))) return;
        byte[] rewritten = singleEntries(jar, archiveKey);
        Path staged = WorkFolder.createTempFile("retromod-nested-entries-", ".jar");
        try {
            Files.write(staged, rewritten);
            Files.move(staged, jar, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(staged);
        }
    }

    /** Whether the jar's central directory names an entry twice. */
    static boolean repeatsEntries(byte[] jar) {
        // Dandelion, which SkyBlocker bundles, lists its fabric.mod.json three times: twice for its own file and once
        // for LibNinePatch's, which its build merged in.
        List<String> names = centralDirectoryNames(jar);
        if (names == null) return false;
        Set<String> seen = new HashSet<>();
        for (String name : names) {
            if (!name.endsWith("/") && !seen.add(name)) return true;
        }
        return false;
    }

    private static byte[] singleEntries(Path jar, String archiveKey) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipFile zip = new ZipFile(jar.toFile());
             ZipOutputStream out = new ZipOutputStream(new BoundedOutput(bytes, MAX_OUTPUT))) {
            // Entries keep the order of their first record.
            Map<String, ZipEntry> firstRecords = new LinkedHashMap<>();
            Set<String> repeated = new LinkedHashSet<>();
            for (Enumeration<? extends ZipEntry> entries = zip.entries(); entries.hasMoreElements(); ) {
                ZipEntry entry = entries.nextElement();
                String name = ZipSecurity.safeEntryName(entry.getName());
                if (firstRecords.putIfAbsent(name, entry) != null && !entry.isDirectory()) repeated.add(name);
            }
            Map<String, List<byte[]>> streamed = streamedCopies(jar, repeated);
            for (Map.Entry<String, ZipEntry> record : firstRecords.entrySet()) {
                String name = record.getKey();
                // getEntry answers with the last record of a name, as the loader's file system does.
                byte[] data = record.getValue().isDirectory() ? new byte[0]
                        : read(zip, zip.getEntry(record.getValue().getName()));
                if (repeated.contains(name)) {
                    refuseAmbiguousCopy(name, data, streamed.getOrDefault(name, List.of()), archiveKey);
                }
                ZipEntry copy = new ZipEntry(name);
                copy.setTime(record.getValue().getTime());
                out.putNextEntry(copy);
                out.write(data);
                out.closeEntry();
            }
            LOGGER.debug(RetromodLog.DETAIL, "{} lists {} more than once; Retromod keeps the copy the loader reads",
                    archiveKey, repeated);
        }
        return bytes.toByteArray();
    }

    /** Refuses a repeated class or loader metadata file unless every reader would get the kept copy. */
    private static void refuseAmbiguousCopy(String name, byte[] kept, List<byte[]> streamed, String archiveKey)
            throws IOException {
        boolean classFile = name.endsWith(".class");
        boolean metadata = STREAMED_METADATA.contains(name);
        if (!classFile && !metadata) return;
        // Two different classes under one name run differently by reader, and a loader streams its metadata file and
        // takes the first copy, so only that one has to match.
        boolean agree = streamed.isEmpty() || (metadata
                ? Arrays.equals(streamed.get(0), kept)
                : streamed.stream().allMatch(copy -> Arrays.equals(copy, kept)));
        if (!agree) throw new IOException("duplicate nested JAR entry: " + archiveKey + "!/" + name);
    }

    /** The copies of each repeated class or metadata file in stream order, as a loader streaming the jar meets them. */
    private static Map<String, List<byte[]>> streamedCopies(Path jar, Set<String> repeated) throws IOException {
        Map<String, List<byte[]>> copies = new HashMap<>();
        long remaining = MAX_OUTPUT;
        try (InputStream in = Files.newInputStream(jar); ZipInputStream zip = new ZipInputStream(in)) {
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
                String name = ZipSecurity.safeEntryName(entry.getName());
                if (!repeated.contains(name) || !(name.endsWith(".class") || STREAMED_METADATA.contains(name))) continue;
                if (remaining <= 0) throw new IOException("bundled jar repeats more than " + MAX_OUTPUT + " bytes");
                byte[] data = ZipSecurity.safeReadAllBytes(zip, Math.min(ZipSecurity.MAX_CLASS_ENTRY_SIZE, remaining));
                remaining -= data.length;
                copies.computeIfAbsent(name, key -> new ArrayList<>()).add(data);
            }
        }
        return copies;
    }

    private static byte[] read(ZipFile zip, ZipEntry entry) throws IOException {
        try (InputStream in = zip.getInputStream(entry)) {
            return ZipSecurity.safeReadAllBytes(in, MAX_OUTPUT);
        }
    }

    /** The names in the central directory in record order, or null when it cannot be read. */
    private static List<String> centralDirectoryNames(byte[] jar) {
        int end = -1;
        for (int at = jar.length - END_RECORD_SIZE; at >= Math.max(0, jar.length - END_RECORD_SIZE - MAX_COMMENT); at--) {
            if (readInt(jar, at) == END_RECORD) {
                end = at;
                break;
            }
        }
        if (end < 0) return null;
        int count = readShort(jar, end + 10);
        long size = readInt(jar, end + 12) & 0xFFFFFFFFL;
        // Bytes in front of the archive shift every offset, so the directory is found from the end record.
        long start = end - size;
        if (count == 0xFFFF || start < 0) return null;
        List<String> names = new ArrayList<>(count);
        int at = (int) start;
        for (int index = 0; index < count; index++) {
            if (at + 46 > end || readInt(jar, at) != DIRECTORY_RECORD) return null;
            int nameLength = readShort(jar, at + 28);
            int extraLength = readShort(jar, at + 30);
            int commentLength = readShort(jar, at + 32);
            if (at + 46 + nameLength > end) return null;
            names.add(new String(jar, at + 46, nameLength, StandardCharsets.UTF_8));
            at += 46 + nameLength + extraLength + commentLength;
        }
        return names;
    }

    private static int readShort(byte[] bytes, int at) {
        return (bytes[at] & 0xFF) | ((bytes[at + 1] & 0xFF) << 8);
    }

    private static int readInt(byte[] bytes, int at) {
        return readShort(bytes, at) | (readShort(bytes, at + 2) << 16);
    }

    /** Stops a rewrite that grows past what a bundled jar may hold. */
    private static final class BoundedOutput extends OutputStream {
        private final OutputStream target;
        private long left;

        BoundedOutput(OutputStream target, long limit) {
            this.target = target;
            this.left = limit;
        }

        @Override
        public void write(int b) throws IOException {
            write(new byte[] {(byte) b}, 0, 1);
        }

        @Override
        public void write(byte[] data, int offset, int length) throws IOException {
            left -= length;
            if (left < 0) throw new IOException("bundled jar grows past " + MAX_OUTPUT + " bytes when its entries are read once");
            target.write(data, offset, length);
        }
    }
}
