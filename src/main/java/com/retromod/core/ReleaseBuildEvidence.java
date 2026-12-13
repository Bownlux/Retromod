/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import com.retromod.util.ZipSecurity;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Tells from a jar's classes whether it was built for the host or for the release before it. */
public final class ReleaseBuildEvidence {

    /** What the jar's classes show. */
    public enum Verdict {
        /** A class names something only the host has, so the jar knows the host, alone or beside older code. */
        HOST,
        /** A class names something the release before the host had and the host lacks, and nothing new. */
        PREVIOUS,
        /** Neither, or Retromod has no names for this host. */
        NONE
    }

    private static final String TABLE_FOLDER = "/retromod/release-names/";
    private static final Pattern TYPE_IN_DESCRIPTOR = Pattern.compile("L([^;<>]+);");
    private static final Pattern RELEASE_LINE = Pattern.compile("^(\\d+\\.\\d+)");
    private static final long MAX_SCAN_BYTES = ZipSecurity.DEFAULT_MAX_TOTAL_SIZE;
    private static final int MAX_REMEMBERED_JARS = 512;

    private static final Map<String, Optional<Table>> TABLES = new ConcurrentHashMap<>();
    private static final Map<JarStamp, Verdict> VERDICTS = new ConcurrentHashMap<>();

    private ReleaseBuildEvidence() {}

    /** The release before {@code host} that Retromod has names for, or null. */
    public static String previousRelease(String host) {
        return table(host).map(Table::previous).orElse(null);
    }

    /** What the classes at the top level of {@code jar} show about the release it was built for, on {@code host}. */
    public static Verdict judge(Path jar, String host) {
        Optional<Table> table = table(host);
        if (jar == null || table.isEmpty()) return Verdict.NONE;
        // Detection runs several times per jar on one launch, so the answer is kept per file and host.
        JarStamp stamp = JarStamp.of(jar, host);
        if (stamp == null) return Verdict.NONE;
        if (VERDICTS.size() > MAX_REMEMBERED_JARS) VERDICTS.clear();
        return VERDICTS.computeIfAbsent(stamp, key -> scan(key.path(), table.get()));
    }

    private static Verdict scan(Path jar, Table table) {
        try (JarFile file = new JarFile(jar.toFile(), false)) {
            Names found = new Names();
            long budget = MAX_SCAN_BYTES;
            Enumeration<JarEntry> entries = file.entries();
            while (entries.hasMoreElements() && budget > 0 && !found.host) {
                JarEntry entry = entries.nextElement();
                String name = entry.getName();
                // Nested jars are mods of their own, and META-INF/versions holds copies for newer Java.
                if (!name.endsWith(".class") || name.startsWith("META-INF/")) continue;
                byte[] bytes;
                try (InputStream in = file.getInputStream(entry)) {
                    bytes = ZipSecurity.safeReadAllBytes(in, Math.min(ZipSecurity.MAX_CLASS_ENTRY_SIZE, budget));
                }
                budget -= bytes.length;
                found.read(bytes, table);
            }
            if (found.host) return Verdict.HOST;
            return found.previous ? Verdict.PREVIOUS : Verdict.NONE;
        } catch (IOException | RuntimeException unreadable) {
            // An unreadable jar keeps what its metadata says.
            return Verdict.NONE;
        }
    }

    /** What the classes read so far name. */
    private static final class Names {
        boolean host;
        boolean previous;

        void read(byte[] classBytes, Table table) {
            ConstantPool pool = ConstantPool.read(classBytes);
            if (pool == null) return;
            for (int index = 1; index < pool.size(); index++) {
                String key = pool.nameOrMember(index);
                if (key != null) note(key, table);
                String text = pool.utf8(index);
                if (text != null && text.indexOf(';') >= 0) {
                    // A descriptor, signature or annotation names classes as L...; even where no class constant does.
                    Matcher type = TYPE_IN_DESCRIPTOR.matcher(text);
                    while (type.find()) note(type.group(1), table);
                }
            }
        }

        private void note(String key, Table table) {
            if (table.added().contains(key)) host = true;
            else if (table.gone().contains(key)) previous = true;
        }
    }

    /** The constant pool of one class, read only as far as names need. */
    private record ConstantPool(byte[] bytes, int[] offsets, byte[] tags) {

        static ConstantPool read(byte[] bytes) {
            try {
                if (bytes.length < 10 || readInt(bytes, 0) != 0xCAFEBABE) return null;
                int count = readShort(bytes, 8);
                int[] offsets = new int[count];
                byte[] tags = new byte[count];
                int at = 10;
                for (int index = 1; index < count; index++) {
                    byte tag = bytes[at];
                    tags[index] = tag;
                    offsets[index] = at + 1;
                    at += 1 + switch (tag) {
                        case 1 -> 2 + readShort(bytes, at + 1);
                        case 3, 4, 9, 10, 11, 12, 17, 18 -> 4;
                        case 5, 6 -> 8;
                        case 7, 8, 16, 19, 20 -> 2;
                        case 15 -> 3;
                        default -> throw new IllegalArgumentException("constant pool tag " + tag);
                    };
                    // A long or a double takes two slots.
                    if (tag == 5 || tag == 6) index++;
                }
                return new ConstantPool(bytes, offsets, tags);
            } catch (RuntimeException malformed) {
                return null;
            }
        }

        int size() {
            return offsets.length;
        }

        String utf8(int index) {
            if (index <= 0 || index >= offsets.length || tags[index] != 1) return null;
            int at = offsets[index];
            // Minecraft names are ASCII, so the modified UTF-8 needs no decoding to be compared.
            return new String(bytes, at + 2, readShort(bytes, at), StandardCharsets.ISO_8859_1);
        }

        /** A class name, or {@code "owner name descriptor"} for a field or method reference, or null. */
        String nameOrMember(int index) {
            int at = offsets[index];
            switch (tags[index]) {
                case 7:
                    return utf8(readShort(bytes, at));
                case 9, 10, 11: {
                    int ownerIndex = readShort(bytes, at);
                    int nameAndType = readShort(bytes, at + 2);
                    if (ownerIndex >= offsets.length || nameAndType >= offsets.length || tags[nameAndType] != 12) {
                        return null;
                    }
                    String owner = tags[ownerIndex] == 7 ? utf8(readShort(bytes, offsets[ownerIndex])) : null;
                    String name = utf8(readShort(bytes, offsets[nameAndType]));
                    String descriptor = utf8(readShort(bytes, offsets[nameAndType] + 2));
                    return owner == null || name == null || descriptor == null ? null
                            : owner + " " + name + " " + descriptor;
                }
                default:
                    return null;
            }
        }

        private static int readShort(byte[] bytes, int at) {
            return ((bytes[at] & 0xFF) << 8) | (bytes[at + 1] & 0xFF);
        }

        private static int readInt(byte[] bytes, int at) {
            return (readShort(bytes, at) << 16) | readShort(bytes, at + 2);
        }
    }

    /** The names one host release added and the ones its previous release had that it lacks. */
    private record Table(String previous, Set<String> gone, Set<String> added) {}

    // One table per release line, such as 26.4 for every 26.4.x host.
    private static Optional<Table> table(String host) {
        if (host == null) return Optional.empty();
        Matcher line = RELEASE_LINE.matcher(host.trim());
        if (!line.find()) return Optional.empty();
        return TABLES.computeIfAbsent(line.group(1), ReleaseBuildEvidence::loadTable);
    }

    private static Optional<Table> loadTable(String line) {
        InputStream in = ReleaseBuildEvidence.class.getResourceAsStream(TABLE_FOLDER + line + ".tsv");
        if (in == null) return Optional.empty();
        String previous = null;
        Set<String> gone = new HashSet<>();
        Set<String> added = new HashSet<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            for (String row; (row = reader.readLine()) != null; ) {
                int tab = row.indexOf('\t');
                if (row.startsWith("#") || tab < 0) continue;
                String kind = row.substring(0, tab);
                String name = row.substring(tab + 1);
                switch (kind) {
                    case "previous" -> previous = name;
                    case "-" -> gone.add(name);
                    case "+" -> added.add(name);
                    default -> { }
                }
            }
        } catch (IOException unreadable) {
            return Optional.empty();
        }
        return previous == null ? Optional.empty() : Optional.of(new Table(previous, Set.copyOf(gone), Set.copyOf(added)));
    }

    /** A jar by path, size and modification time, judged for one host. */
    private record JarStamp(Path path, long size, long modified, String host) {
        static JarStamp of(Path jar, String host) {
            try {
                Path absolute = jar.toAbsolutePath().normalize();
                return new JarStamp(absolute, Files.size(absolute), Files.getLastModifiedTime(absolute).toMillis(), host);
            } catch (IOException | RuntimeException unreadable) {
                return null;
            }
        }
    }
}
