/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.retromod.inplace.WorkFolder;
import com.retromod.util.ArchiveLimits;
import com.retromod.util.JsonSecurity;
import com.retromod.util.McReflect;
import com.retromod.util.ZipSecurity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** The translated jars a jar carries for its loader to load, as libraries its own classes call into. */
final class BundledJars implements AutoCloseable {

    static final BundledJars NONE = new BundledJars(SyntheticLibraries.create(), null);

    /** The most bundled jars one embed reads; a jar with more keeps its own copy of every stand-in. */
    static final int MAX_BUNDLED_JARS = 512;

    private static final Logger LOGGER = LoggerFactory.getLogger("Retromod");

    private static final String FABRIC_FOLDER = "META-INF/jars/";
    private static final String FORGE_FOLDER = "META-INF/jarjar/";
    private static final List<String> FOLDERS = List.of(FABRIC_FOLDER, FORGE_FOLDER);
    private static final String FABRIC_METADATA = "fabric.mod.json";
    private static final String QUILT_METADATA = "quilt.mod.json";
    private static final String JARJAR_METADATA = FORGE_FOLDER + "metadata.json";
    private static final List<String> FORGE_TOMLS = List.of("META-INF/mods.toml", "META-INF/neoforge.mods.toml");
    private static final long MAX_METADATA_BYTES = 1024 * 1024;

    private final SyntheticLibraries libraries;
    // A folder of copies made for this embed only; null when the jars are read where they lie.
    private final Path copies;

    private BundledJars(SyntheticLibraries libraries, Path copies) {
        this.libraries = libraries;
        this.copies = copies;
    }

    /** Whether an entry is a jar in a folder Fabric, Quilt, Forge or NeoForge opens bundled jars from. */
    static boolean isBundledJar(String entryName) {
        if (!entryName.endsWith(".jar")) return false;
        for (String folder : FOLDERS) {
            if (entryName.startsWith(folder)) return true;
        }
        return false;
    }

    /** The bundled jars of an extracted mod, read where they lie; none when they cannot be listed. */
    static BundledJars inFolder(Path modDir) {
        try {
            Set<String> names = loadedBy(name -> {
                Path file = ZipSecurity.safeResolve(modDir, name);
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return null;
                try (InputStream in = Files.newInputStream(file)) {
                    return ZipSecurity.safeReadAllBytes(in, MAX_METADATA_BYTES);
                }
            });
            if (names.isEmpty()) return NONE;
            if (names.size() > MAX_BUNDLED_JARS) throw tooMany(names.size());
            SyntheticLibraries libraries = SyntheticLibraries.create();
            for (String name : names) {
                Path jar = ZipSecurity.safeResolve(modDir, name);
                if (Files.isRegularFile(jar, LinkOption.NOFOLLOW_LINKS)) libraries.add(jar);
            }
            return libraries.isEmpty() ? NONE : new BundledJars(libraries, null);
        } catch (IOException e) {
            return none(modDir.getFileName(), e);
        }
    }

    /** The bundled jars of a jar on disk, copied to a private folder while the embed reads them. */
    static BundledJars inJar(ZipFile zip) {
        Entries jar = name -> {
            ZipEntry entry = zip.getEntry(name);
            if (entry == null || entry.isDirectory()) return null;
            try (InputStream in = zip.getInputStream(entry)) {
                return ZipSecurity.safeReadAllBytes(in, MAX_METADATA_BYTES);
            }
        };
        return copied(zip.getName(), jar, name -> {
            ZipEntry entry = zip.getEntry(name);
            return entry == null || entry.isDirectory() ? null : zip.getInputStream(entry);
        });
    }

    /** The bundled jars among a jar's entries held in memory, copied to a private folder while the embed reads them. */
    static BundledJars inEntries(Map<String, byte[]> entries) {
        return copied("a nested jar", entries::get, name -> {
            byte[] bytes = entries.get(name);
            return bytes == null ? null : new ByteArrayInputStream(bytes);
        });
    }

    // A jar whose bundled jars cannot be copied keeps its own copy of every stand-in, as before bundled jars were read.
    private static BundledJars copied(Object where, Entries jar, Opener opener) {
        Path folder = null;
        try {
            Set<String> names = loadedBy(jar);
            if (names.isEmpty()) return NONE;
            if (names.size() > MAX_BUNDLED_JARS) throw tooMany(names.size());
            folder = WorkFolder.createTempDirectory("retromod-bundled-");
            SyntheticLibraries libraries = SyntheticLibraries.create();
            // The copies count against the same total a jar's own entries may unpack to.
            long left = ArchiveLimits.maxTotalBytes();
            int index = 0;
            // Each copy takes a plain numbered name, so no entry name reaches the file system.
            for (String name : names) {
                Path copy = folder.resolve("bundled-" + index++ + ".jar");
                try (InputStream in = opener.open(name)) {
                    if (in == null) continue;
                    left -= ZipSecurity.copyBounded(in, copy, Math.min(ZipSecurity.DEFAULT_MAX_ENTRY_SIZE, left), name);
                }
                libraries.add(copy);
            }
            return new BundledJars(libraries, folder);
        } catch (IOException e) {
            if (folder != null) deleteFolder(folder);
            return none(where, e);
        }
    }

    /** The bundled jars the loader that runs a jar loads: those its metadata lists in that loader's folder. */
    private static Set<String> loadedBy(Entries jar) throws IOException {
        byte[] fabric = jar.read(FABRIC_METADATA);
        byte[] quilt = jar.read(QUILT_METADATA);
        boolean forge = false;
        for (String toml : FORGE_TOMLS) forge |= jar.read(toml) != null;
        // A jar for one loader family runs there; one for both, or for neither, runs where Retromod translates for.
        boolean onForge = (fabric != null || quilt != null) == forge ? forgeFamilyTarget() : forge;
        Set<String> listed;
        if (onForge) {
            listed = listedJars(jar.read(JARJAR_METADATA), "jars");
        } else {
            // With both files present, only a jar both list is loaded by Fabric and by Quilt alike.
            listed = fabric != null ? listedJars(fabric, "jars") : listedJars(quilt, "quilt_loader", "jars");
            if (fabric != null && quilt != null) listed.retainAll(listedJars(quilt, "quilt_loader", "jars"));
        }
        String folder = onForge ? FORGE_FOLDER : FABRIC_FOLDER;
        Set<String> loaded = new TreeSet<>();
        for (String name : listed) {
            if (name.startsWith(folder) && name.endsWith(".jar")) loaded.add(ZipSecurity.safeEntryName(name));
        }
        return loaded;
    }

    // Retromod translates for Forge or NeoForge when it runs there or the CLI was told to.
    private static boolean forgeFamilyTarget() {
        return McReflect.isNeoForge() || McReflect.isForge() || McReflect.isForceForge();
    }

    /** The jar paths a metadata file lists under {@code keys}, each a string or an object naming its file or path. */
    private static Set<String> listedJars(byte[] json, String... keys) throws IOException {
        Set<String> names = new TreeSet<>();
        if (json == null) return names;
        JsonSecurity.validate(json, MAX_METADATA_BYTES, JsonSecurity.DEFAULT_MAX_DEPTH, "bundled jar list");
        JsonElement node;
        try {
            node = JsonParser.parseString(new String(json, StandardCharsets.UTF_8));
        } catch (RuntimeException e) {
            throw new IOException("unreadable bundled jar list: " + e.getMessage(), e);
        }
        for (String key : keys) node = node != null && node.isJsonObject() ? node.getAsJsonObject().get(key) : null;
        if (node == null || !node.isJsonArray()) return names;
        for (JsonElement listed : node.getAsJsonArray()) {
            JsonElement path = listed;
            if (listed.isJsonObject()) {
                JsonObject entry = listed.getAsJsonObject();
                path = entry.has("file") ? entry.get("file") : entry.get("path");
            }
            if (path != null && path.isJsonPrimitive() && path.getAsJsonPrimitive().isString()) {
                String name = path.getAsString();
                names.add(name.startsWith("/") ? name.substring(1) : name);
            }
        }
        return names;
    }

    private static IOException tooMany(int count) {
        return new IOException("it bundles " + count + " jars, more than " + MAX_BUNDLED_JARS);
    }

    private static BundledJars none(Object where, IOException e) {
        LOGGER.debug("Could not read the jars bundled in {}; the jar keeps its own copy of each stand-in: {}",
                where, e.toString());
        return NONE;
    }

    boolean isEmpty() {
        return libraries.isEmpty();
    }

    /** These jars under {@code outer}, which wins a class both define, as loaders keep a top-level mod over a bundled one. */
    SyntheticLibraries under(SyntheticLibraries outer) {
        if (isEmpty()) return outer;
        return libraries.plus(outer == null ? SyntheticLibraries.NONE : outer);
    }

    /** Whether one of these jars holds the relocated copy, which then travels inside the jar. */
    boolean holdsCopy(String relocated) {
        return libraries.holdsCopy(relocated);
    }

    /** The links of {@code borrowed} that point outside these jars. */
    Map<String, String> outside(Map<String, String> borrowed) {
        Map<String, String> outside = new TreeMap<>();
        borrowed.forEach((standIn, relocated) -> {
            if (!holdsCopy(relocated)) outside.put(standIn, relocated);
        });
        return outside;
    }

    /** The copies of {@code borrowed} that these jars hold. */
    Set<String> inside(Map<String, String> borrowed) {
        Set<String> inside = new TreeSet<>();
        for (String relocated : borrowed.values()) {
            if (holdsCopy(relocated)) inside.add(relocated);
        }
        return inside;
    }

    /** The copies of {@code crossed} that lie outside these jars. */
    Set<String> outside(Set<String> crossed) {
        Set<String> outside = new TreeSet<>();
        for (String relocated : crossed) {
            if (!holdsCopy(relocated)) outside.add(relocated);
        }
        return outside;
    }

    @Override
    public void close() {
        if (copies != null) deleteFolder(copies);
    }

    private static void deleteFolder(Path folder) {
        try (var files = Files.walk(folder)) {
            files.sorted(Comparator.reverseOrder()).forEach(file -> {
                try {
                    Files.deleteIfExists(file);
                } catch (IOException ignored) {
                    // Nothing reads a copy left behind again.
                }
            });
        } catch (IOException ignored) {
            // The folder is gone already.
        }
    }

    /** Reads one entry of the jar being embedded, or returns null when it has none by that name. */
    private interface Entries {
        byte[] read(String name) throws IOException;
    }

    /** Opens one bundled entry by name, or returns null when the jar has none by that name. */
    private interface Opener {
        InputStream open(String name) throws IOException;
    }
}
