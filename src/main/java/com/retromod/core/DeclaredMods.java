/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.retromod.util.JsonSecurity;
import com.retromod.util.ZipSecurity;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/** The mod ids a jar's metadata names as its own, and the library mods it declares as required. */
public record DeclaredMods(Set<String> ids, Set<String> required) {

    /** A jar with no metadata Retromod reads. */
    public static final DeclaredMods NONE = new DeclaredMods(Set.of(), Set.of());

    private static final long MAX_METADATA_BYTES = 2L * 1024 * 1024;
    private static final List<String> TOMLS = List.of("META-INF/mods.toml", "META-INF/neoforge.mods.toml");
    private static final Set<String> METADATA = Set.of("fabric.mod.json", "quilt.mod.json",
            "META-INF/mods.toml", "META-INF/neoforge.mods.toml");
    // Minecraft, Java and the loaders are never library mods.
    private static final Set<String> PLATFORM = Set.of("minecraft", "java", "fabricloader", "fabric", "fabric-api",
            "forge", "neoforge", "quilt_loader", "quilted_fabric_api");

    public DeclaredMods {
        // Kept in file order, so a message naming several mods names them as the metadata does.
        ids = Collections.unmodifiableSet(new LinkedHashSet<>(ids));
        required = Collections.unmodifiableSet(new LinkedHashSet<>(required));
    }

    /** Reads one jar entry, or returns null when the jar has none. */
    @FunctionalInterface
    interface Entries {
        byte[] read(String name) throws IOException;
    }

    /** What the jar's fabric.mod.json, quilt.mod.json and mods tomls declare; NONE when it cannot be read. */
    public static DeclaredMods ofJar(Path jar) {
        if (jar == null) return NONE;
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            return inZip(zip);
        } catch (IOException | RuntimeException unreadable) {
            return NONE;
        }
    }

    /** As {@link #ofJar(Path)}, for a jar held in memory, such as one bundled in another. */
    public static DeclaredMods ofJar(byte[] jar) {
        if (jar == null) return NONE;
        try (InputStream in = new ByteArrayInputStream(jar)) {
            return ofStream(in, RetromodTransformer.NestedArchiveBudget.defaults());
        } catch (IOException | RuntimeException unreadable) {
            return NONE;
        }
    }

    /** The mod ids of the jars directly in a jar's bundled-jar folders, which load with it. */
    public static Set<String> bundledIds(Path jar) {
        Set<String> ids = new LinkedHashSet<>();
        if (jar == null) return ids;
        // One budget for the jar and everything it bundles, as Retromod's other readers of bundled jars keep.
        RetromodTransformer.NestedArchiveBudget budget = RetromodTransformer.NestedArchiveBudget.defaults();
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            for (Enumeration<? extends ZipEntry> entries = zip.entries(); entries.hasMoreElements(); ) {
                ZipEntry entry = entries.nextElement();
                budget.reserve(0, entry.getName());
                if (!BundledJarClasses.isBundledJar(entry.getName())) continue;
                try (InputStream in = zip.getInputStream(entry)) {
                    ids.addAll(idsIn(in, budget));
                }
            }
        } catch (IOException | RuntimeException unreadable) {
            // A jar that cannot be read in full, or runs past the budget, keeps the ids found so far.
        }
        return ids;
    }

    /** As {@link #bundledIds(Path)}, for a jar held in memory. */
    public static Set<String> bundledIds(byte[] jar) {
        Set<String> ids = new LinkedHashSet<>();
        if (jar == null) return ids;
        RetromodTransformer.NestedArchiveBudget budget = RetromodTransformer.NestedArchiveBudget.defaults();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(jar))) {
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
                // The bundled jar is read from the open stream, which must stay open for the entries after it.
                if (BundledJarClasses.isBundledJar(entry.getName())) {
                    budget.reserve(0, entry.getName());
                    ids.addAll(idsIn(new KeptOpen(zip), budget));
                } else {
                    readEntry(zip, entry, false, budget);
                }
            }
        } catch (IOException | RuntimeException unreadable) {
            // A jar that cannot be read in full, or runs past the budget, keeps the ids found so far.
        }
        return ids;
    }

    /** The mod ids the jar a stream holds names as its own; none when it cannot be read, so the next jar is still read. */
    private static Set<String> idsIn(InputStream in, RetromodTransformer.NestedArchiveBudget budget) {
        try {
            return ofStream(in, budget).ids();
        } catch (IOException | RuntimeException unreadable) {
            // Once the shared budget is spent, the next jar's first entry fails at once.
            return Set.of();
        }
    }

    /** What the jar a stream holds declares; only its metadata entries are kept, and every entry counts against the budget. */
    private static DeclaredMods ofStream(InputStream in, RetromodTransformer.NestedArchiveBudget budget)
            throws IOException {
        Map<String, byte[]> metadata = new HashMap<>();
        try (ZipInputStream zip = new ZipInputStream(in)) {
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
                boolean wanted = !entry.isDirectory() && METADATA.contains(entry.getName())
                        && !metadata.containsKey(entry.getName());
                byte[] bytes = readEntry(zip, entry, wanted, budget);
                if (wanted) metadata.put(entry.getName(), bytes);
            }
        }
        return read(metadata::get);
    }

    /** Reads the rest of a stream's current entry, skipped ones too, within the budget; returns its bytes when kept. */
    private static byte[] readEntry(ZipInputStream zip, ZipEntry entry, boolean keep,
            RetromodTransformer.NestedArchiveBudget budget) throws IOException {
        // A skipped entry is still inflated to reach the next one, so it is counted like a read one.
        long allowance = budget.beginRead(keep ? MAX_METADATA_BYTES : ZipSecurity.DEFAULT_MAX_ENTRY_SIZE, entry.getName());
        ByteArrayOutputStream kept = keep ? new ByteArrayOutputStream() : null;
        long read = ZipSecurity.copyBounded(zip, kept != null ? kept : OutputStream.nullOutputStream(), allowance,
                entry.getName());
        budget.completeRead(allowance, read);
        return kept != null ? kept.toByteArray() : null;
    }

    /** A stream whose close leaves the stream below it open. */
    private static final class KeptOpen extends FilterInputStream {
        KeptOpen(InputStream in) {
            super(in);
        }

        @Override
        public void close() {
            // The outer jar's stream is closed by its own reader.
        }
    }

    /** As {@link #ofJar(Path)}, for a jar that is already open. */
    static DeclaredMods inZip(ZipFile zip) {
        return read(name -> {
            ZipEntry entry = zip.getEntry(name);
            if (entry == null || entry.isDirectory()) return null;
            try (InputStream in = zip.getInputStream(entry)) {
                return ZipSecurity.safeReadAllBytes(in, MAX_METADATA_BYTES);
            }
        });
    }

    /** Reads every metadata file the jar has; one that cannot be parsed adds nothing. */
    static DeclaredMods read(Entries entries) {
        Set<String> ids = new LinkedHashSet<>();
        Set<String> required = new LinkedHashSet<>();
        readFabric(text(entries, "fabric.mod.json"), ids, required);
        readQuilt(text(entries, "quilt.mod.json"), ids, required);
        for (String toml : TOMLS) readToml(text(entries, toml), ids, required);
        required.removeIf(DeclaredMods::isPlatform);
        // A mod of the same jar is never a library it lacks, as when one [[mods]] entry requires another.
        required.removeAll(ids);
        return ids.isEmpty() && required.isEmpty() ? NONE : new DeclaredMods(ids, required);
    }

    /** Minecraft, Java, a loader, or a module of Fabric API or QSL, which Retromod never translates as a library. */
    static boolean isPlatform(String id) {
        if (PLATFORM.contains(id)) return true;
        // Fabric API's modules are nested jars named fabric-*; the language adapters are real library mods.
        return (id.startsWith("fabric-") && !id.startsWith("fabric-language-")) || id.startsWith("quilt_");
    }

    private static String text(Entries entries, String name) {
        try {
            byte[] bytes = entries.read(name);
            return bytes == null ? null : new String(bytes, StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException unreadable) {
            return null;
        }
    }

    // ---- fabric.mod.json and quilt.mod.json ----

    /** fabric.mod.json: its id and provides, and the keys of depends. */
    private static void readFabric(String json, Set<String> ids, Set<String> required) {
        JsonObject root = jsonObject(json);
        if (root == null) return;
        addString(ids, root.get("id"));
        for (JsonElement provided : array(root.get("provides"))) addString(ids, provided);
        if (root.get("depends") instanceof JsonObject depends) {
            for (String modId : depends.keySet()) addId(required, modId);
        }
    }

    /** quilt.mod.json: the loader block's id and provides, and each depends entry that is not optional or conditional. */
    private static void readQuilt(String json, Set<String> ids, Set<String> required) {
        JsonObject root = jsonObject(json);
        if (root == null || !(root.get("quilt_loader") instanceof JsonObject loader)) return;
        addString(ids, loader.get("id"));
        for (JsonElement provided : array(loader.get("provides"))) {
            addString(ids, provided instanceof JsonObject object ? object.get("id") : provided);
        }
        for (JsonElement dependency : array(loader.get("depends"))) {
            // An array lists alternatives, any one of which will do, so none of them is required.
            if (dependency instanceof JsonObject object) {
                JsonElement flag = object.get("optional");
                boolean optional = flag != null && flag.isJsonPrimitive() && flag.getAsJsonPrimitive().isBoolean()
                        && flag.getAsBoolean();
                if (!optional && !object.has("unless")) addString(required, object.get("id"));
            } else {
                addString(required, dependency);
            }
        }
    }

    private static JsonObject jsonObject(String json) {
        if (json == null) return null;
        try {
            JsonSecurity.validate(json, MAX_METADATA_BYTES, JsonSecurity.DEFAULT_MAX_DEPTH, "mod metadata");
            return JsonParser.parseString(json) instanceof JsonObject object ? object : null;
        } catch (IOException | JsonParseException | IllegalStateException unreadable) {
            return null;
        }
    }

    private static JsonArray array(JsonElement element) {
        return element instanceof JsonArray array ? array : new JsonArray();
    }

    /** Adds a string value as a mod id, without the Maven group a Quilt id may carry. */
    private static void addString(Set<String> into, JsonElement element) {
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) return;
        String id = element.getAsString().trim();
        addId(into, id.substring(id.lastIndexOf(':') + 1));
    }

    // ---- mods.toml and neoforge.mods.toml ----

    /** Each mods entry's modId, and each dependency entry's modId when it is required, in both TOML forms. */
    private static void readToml(String toml, Set<String> ids, Set<String> required) {
        if (toml == null) return;
        for (ModsTomlEntries.Entry entry : ModsTomlEntries.read(toml)) {
            if (entry.isMod()) addId(ids, entry.get("modId"));
            else if (isRequired(entry.texts())) addId(required, entry.get("modId"));
        }
    }

    /** Whether a dependency entry is required: NeoForge's type wins over Forge's mandatory, and neither means required. */
    private static boolean isRequired(Map<String, String> dependency) {
        // The rule ForgeModMetadata reads, except that an invalid type never makes a library required.
        String type = dependency.get("type");
        if (type != null) return type.trim().toLowerCase(Locale.ROOT).equals("required");
        String mandatory = dependency.get("mandatory");
        return mandatory == null || !mandatory.trim().equalsIgnoreCase("false");
    }

    /** Adds a mod id, unless it is blank or holds other characters than a plain id, as ${mod_id} does. */
    private static void addId(Set<String> into, String id) {
        // A universal jar can ship the toml of a loader it was not built for with its placeholders left in.
        if (id != null && isPlainId(id.trim())) into.add(id.trim());
    }

    /** Whether {@code id} is made only of ASCII letters, digits, _, - and ., so it fits on one line of a link file. */
    static boolean isPlainId(String id) {
        if (id == null || id.isEmpty()) return false;
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            boolean plain = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '_' || c == '-' || c == '.';
            if (!plain) return false;
        }
        return true;
    }
}
