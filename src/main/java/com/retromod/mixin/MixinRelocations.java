/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.retromod.core.FuzzyMethodResolver;
import com.retromod.core.RetromodTransformer;
import com.retromod.util.RetromodLog;
import com.retromod.util.ZipSecurity;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.WeakHashMap;
import java.util.jar.Attributes;
import java.util.jar.Manifest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** Moves an old mixin's hook on a method a newer host moved to another class into a new mixin of the mod's own. */
public final class MixinRelocations {

    private static final Logger LOGGER = LoggerFactory.getLogger("retromod-mixin");
    private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final List<String> SIDES = List.of("mixins", "client", "server");
    private static final Pattern TOML_CONFIG = Pattern.compile("(?s)\\[\\[mixins]][^\\[]*?config\\s*=\\s*[\"']([^\"']+)[\"']");
    // A config larger than any real one is not read, and neither is a class larger than Mixin could use.
    private static final int MAX_CONFIG = 1 << 20;

    /** How a method moved: up to a superclass that other classes share, unchanged to another class, or out from under a hook only its caller can serve. */
    public enum Kind { SUPERCLASS, STATIC, CALLER }

    /**
     * A method a host moved. {@code newOwner} holds it now; a caller move names the call site instead, as
     * {@code newOwner.newName newDesc}, the callee's new descriptor, and where each old argument comes from:
     * {@code i} for the callee's argument {@code i}, {@code CALLER_ARGUMENT + k} for the caller's argument {@code k}.
     * {@code wholeBody} marks a superclass move whose new body makes the old body's calls, so a redirect of one may follow it.
     */
    public record Move(Kind kind, String oldOwner, String name, String desc, String newOwner, String newName, String newDesc,
            String calleeDesc, List<Integer> oldArguments, boolean wholeBody) {}

    /** Added to a caller's argument index in {@link Move#oldArguments()}. */
    public static final int CALLER_ARGUMENT = 100;

    /** The moves the current mod's chain registered for one owner and method name. */
    @FunctionalInterface
    interface Lookup {
        List<Move> movesOf(String owner, String name);
    }

    // Moves belong to one transformer's registration set and leave with it; each map answers for the current mod's chain.
    private static final Map<RetromodTransformer, Map<String, List<Move>>> MOVES =
            Collections.synchronizedMap(new WeakHashMap<>());

    private MixinRelocations() {}

    /** Registers a method {@code oldOwner} declared that the host left only to its superclass {@code newOwner}. */
    public static void registerSuperclassMove(RetromodTransformer t, String oldOwner, String name, String desc, String newOwner) {
        registerSuperclassMove(t, oldOwner, name, desc, newOwner, false);
    }

    /** As above; {@code wholeBody} when the superclass's method makes every call the old method made. */
    public static void registerSuperclassMove(RetromodTransformer t, String oldOwner, String name, String desc, String newOwner,
            boolean wholeBody) {
        register(t, new Move(Kind.SUPERCLASS, oldOwner, name, desc, newOwner, name, desc, null, List.of(), wholeBody));
    }

    /** Registers a static method the host moved, unchanged, from {@code oldOwner} to {@code newOwner}. */
    public static void registerStaticMove(RetromodTransformer t, String oldOwner, String name, String desc, String newOwner) {
        register(t, new Move(Kind.STATIC, oldOwner, name, desc, newOwner, name, desc, null, List.of(), false));
    }

    /** Registers a static method whose old arguments only its caller still holds, and the one call site that does. */
    public static void registerCallerMove(RetromodTransformer t, String calleeOwner, String name, String oldDesc, String newCalleeDesc,
            String caller, String callerName, String callerDesc, Integer... oldArguments) {
        register(t, new Move(Kind.CALLER, calleeOwner, name, oldDesc, caller, callerName, callerDesc, newCalleeDesc,
                List.of(oldArguments), false));
    }

    /** Registers each superclass move in a table resource of {@code old owner, name descriptor, new owner[, whole]} rows. */
    public static void registerSuperclassMoves(RetromodTransformer t, String resource) {
        try (InputStream in = MixinRelocations.class.getResourceAsStream(resource)) {
            if (in == null) {
                LOGGER.warn("Retromod could not find its table {}, so old mixin hooks on methods that moved up stay inactive", resource);
                return;
            }
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            for (String line; (line = reader.readLine()) != null; ) {
                if (line.isBlank() || line.startsWith("#")) continue;
                String[] cells = line.split("\t");
                int paren = cells.length == 3 || cells.length == 4 ? cells[1].indexOf('(') : -1;
                if (paren <= 0) continue;
                // A row is a whole body only when its fourth column says so.
                boolean wholeBody = cells.length == 4 && cells[3].equals("whole");
                registerSuperclassMove(t, cells[0], cells[1].substring(0, paren), cells[1].substring(paren), cells[2], wholeBody);
            }
        } catch (IOException e) {
            LOGGER.warn("Retromod could not read its table {}: {}", resource, e.toString());
        }
    }

    private static void register(RetromodTransformer t, Move move) {
        Map<String, List<Move>> moves;
        synchronized (MOVES) {
            moves = MOVES.computeIfAbsent(t, transformer -> {
                transformer.onRegistrationReset(() -> MOVES.remove(transformer));
                return transformer.newChainMap();
            });
        }
        String key = move.oldOwner() + "." + move.name();
        synchronized (moves) {
            List<Move> before = moves.get(key);
            List<Move> after = new ArrayList<>(before == null ? List.of() : before);
            after.removeIf(existing -> existing.desc().equals(move.desc()));
            after.add(move);
            moves.put(key, List.copyOf(after));
        }
    }

    /** The moves the transformer's current mod takes, or null when its chain registered none. */
    private static Lookup lookupFor(RetromodTransformer t) {
        Map<String, List<Move>> moves = MOVES.get(t);
        if (moves == null) return null;
        return (owner, name) -> {
            List<Move> found = moves.get(owner + "." + name);
            return found == null ? List.of() : found;
        };
    }

    /** Reads and writes one mod's files: an extracted folder, a jar on disk or a jar in memory. */
    interface ModFiles {
        Set<String> names();

        /** The entry's bytes, or null when the mod has none by that name. */
        byte[] read(String name) throws IOException;
    }

    /** Moves the hooks in an extracted mod folder; answers how many files changed. Never fails the transform. */
    public static int applyToDirectory(Path root, RetromodTransformer t) {
        Lookup lookup = lookupFor(t);
        if (lookup == null || root == null || !Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) return 0;
        try {
            Set<String> names = new TreeSet<>();
            try (var walk = Files.walk(root)) {
                walk.filter(file -> Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
                        .forEach(file -> names.add(root.relativize(file).toString().replace('\\', '/')));
            }
            Map<String, byte[]> writes = plan(new ModFiles() {
                @Override
                public Set<String> names() {
                    return names;
                }

                @Override
                public byte[] read(String name) throws IOException {
                    if (!names.contains(name)) return null;
                    return Files.readAllBytes(ZipSecurity.safeResolve(root, name));
                }
            }, lookup, t);
            for (Map.Entry<String, byte[]> write : writes.entrySet()) {
                Path target = ZipSecurity.safeResolve(root, write.getKey());
                Files.createDirectories(target.getParent());
                Files.write(target, write.getValue());
            }
            return writes.size();
        } catch (IOException | RuntimeException e) {
            LOGGER.debug("Left the mixins in {} as they were: {}", root.getFileName(), e.toString());
            return 0;
        }
    }

    /** Moves the hooks in a jar on disk, rewriting it only when something moved. Never fails the transform. */
    public static boolean applyToJar(Path jar, RetromodTransformer t) {
        Lookup lookup = lookupFor(t);
        if (lookup == null || jar == null || !Files.isRegularFile(jar, LinkOption.NOFOLLOW_LINKS)) return false;
        Path copy = null;
        try {
            Map<String, byte[]> writes;
            try (ZipFile zip = new ZipFile(jar.toFile())) {
                Set<String> names = new TreeSet<>();
                for (Enumeration<? extends ZipEntry> entries = zip.entries(); entries.hasMoreElements(); ) {
                    ZipEntry entry = entries.nextElement();
                    if (!entry.isDirectory()) names.add(entry.getName());
                }
                writes = plan(new ModFiles() {
                    @Override
                    public Set<String> names() {
                        return names;
                    }

                    @Override
                    public byte[] read(String name) throws IOException {
                        ZipEntry entry = zip.getEntry(name);
                        if (entry == null || entry.isDirectory()) return null;
                        try (InputStream in = zip.getInputStream(entry)) {
                            return ZipSecurity.safeReadAllBytes(in);
                        }
                    }
                }, lookup, t);
                if (writes.isEmpty()) return false;
                // Every other entry is copied as it is, in its order, and the new classes follow.
                copy = Files.createTempFile(jar.toAbsolutePath().getParent(), "." + jar.getFileName(), ".tmp");
                try (OutputStream out = Files.newOutputStream(copy); ZipOutputStream zipOut = new ZipOutputStream(out)) {
                    Set<String> written = new LinkedHashSet<>();
                    for (Enumeration<? extends ZipEntry> entries = zip.entries(); entries.hasMoreElements(); ) {
                        ZipEntry entry = entries.nextElement();
                        if (!written.add(entry.getName())) continue;
                        zipOut.putNextEntry(new ZipEntry(entry.getName()));
                        byte[] replaced = writes.get(entry.getName());
                        if (replaced != null) {
                            zipOut.write(replaced);
                        } else if (!entry.isDirectory()) {
                            try (InputStream in = zip.getInputStream(entry)) {
                                in.transferTo(zipOut);
                            }
                        }
                        zipOut.closeEntry();
                    }
                    for (Map.Entry<String, byte[]> write : writes.entrySet()) {
                        if (!written.add(write.getKey())) continue;
                        zipOut.putNextEntry(new ZipEntry(write.getKey()));
                        zipOut.write(write.getValue());
                        zipOut.closeEntry();
                    }
                }
            }
            Files.move(copy, jar, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException | RuntimeException e) {
            LOGGER.debug("Left the mixins in {} as they were: {}", jar.getFileName(), e.toString());
            return false;
        } finally {
            if (copy != null) {
                try {
                    Files.deleteIfExists(copy);
                } catch (IOException ignored) {
                    // The jar itself is complete either way.
                }
            }
        }
    }

    /** Moves the hooks in a jar held in memory, such as a nested jar; answers the same bytes when nothing moved. */
    public static byte[] applyToJarBytes(byte[] jar, RetromodTransformer t) {
        Lookup lookup = lookupFor(t);
        if (lookup == null || jar == null) return jar;
        try {
            // Each entry keeps its place, directories included, so a manifest that came first is still first for a JarInputStream.
            Map<String, byte[]> entries = new LinkedHashMap<>();
            Set<String> files = new LinkedHashSet<>();
            try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(jar))) {
                for (ZipEntry entry; (entry = in.getNextEntry()) != null; ) {
                    if (entries.containsKey(entry.getName())) continue;
                    entries.put(entry.getName(), entry.isDirectory() ? null : ZipSecurity.safeReadAllBytes(in));
                    if (!entry.isDirectory()) files.add(entry.getName());
                }
            }
            Map<String, byte[]> writes = plan(new ModFiles() {
                @Override
                public Set<String> names() {
                    return files;
                }

                @Override
                public byte[] read(String name) {
                    return entries.get(name);
                }
            }, lookup, t);
            if (writes.isEmpty()) return jar;
            // Changed files take their old place and the new classes follow, as applyToJar writes them.
            entries.putAll(writes);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(jar.length + 4096);
            try (ZipOutputStream out = new ZipOutputStream(bytes)) {
                for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                    out.putNextEntry(new ZipEntry(entry.getKey()));
                    if (entry.getValue() != null) out.write(entry.getValue());
                    out.closeEntry();
                }
            }
            return bytes.toByteArray();
        } catch (IOException | RuntimeException e) {
            LOGGER.debug("Left the mixins in a nested jar as they were: {}", e.toString());
            return jar;
        }
    }

    private static Map<String, byte[]> plan(ModFiles files, Lookup lookup, RetromodTransformer t) throws IOException {
        FuzzyMethodResolver host = t.getFuzzyResolver();
        if (host == null || !host.isIndexed()) return Map.of();
        return plan(files, lookup, host, t.getClassRedirectsForCurrentMod());
    }

    /** The files to write so each listed mixin's moved hooks live in a new mixin beside it: changed and new entries. */
    static Map<String, byte[]> plan(ModFiles files, Lookup lookup, FuzzyMethodResolver host, Map<String, String> classRedirects)
            throws IOException {
        Map<String, JsonObject> configs = new LinkedHashMap<>();
        for (String name : mixinConfigs(files)) {
            JsonObject config = readConfig(files, name);
            if (config != null) configs.put(name, config);
        }
        if (configs.isEmpty()) return Map.of();
        // Which configs and sides list each mixin class, in the order they list it, and the refmap entries of each.
        Map<String, List<String[]>> listings = new LinkedHashMap<>();
        Map<String, Map<String, String>> refmaps = new LinkedHashMap<>();
        for (Map.Entry<String, JsonObject> config : configs.entrySet()) {
            String base = packageOf(config.getValue());
            if (base == null) continue;
            if (config.getValue().get("refmap") instanceof JsonPrimitive refmap && refmap.isString()) {
                readRefmap(files, refmap.getAsString(), refmaps);
            }
            for (String side : SIDES) {
                JsonElement array = config.getValue().get(side);
                if (array == null || !array.isJsonArray()) continue;
                for (JsonElement entry : array.getAsJsonArray()) {
                    if (!entry.isJsonPrimitive() || !entry.getAsJsonPrimitive().isString()) continue;
                    String mixin = base + entry.getAsString().replace('.', '/');
                    listings.computeIfAbsent(mixin, key -> new ArrayList<>()).add(new String[] {config.getKey(), side});
                }
            }
        }
        java.util.function.Function<String, byte[]> classBytes = name -> {
            try {
                return files.read(name + ".class");
            } catch (IOException e) {
                return null;
            }
        };
        MixinLinkCheck links = new MixinLinkCheck(host, classRedirects, classBytes);
        // A listed mixin can extend another, directly or through classes of the jar, and override the handlers of each.
        Set<String> extended = new LinkedHashSet<>();
        for (String mixin : listings.keySet()) {
            byte[] bytes = classBytes.apply(mixin);
            try {
                for (int hop = 0; bytes != null && hop < 32; hop++) {
                    String superName = new ClassReader(bytes).getSuperName();
                    if (superName == null || !extended.add(superName)) break;
                    bytes = classBytes.apply(superName);
                }
            } catch (RuntimeException unreadable) {
                // An unreadable class may extend any of them, so none counts as unextended.
                extended = null;
                break;
            }
        }
        Map<String, byte[]> writes = new LinkedHashMap<>();
        Set<String> taken = new LinkedHashSet<>(files.names());
        Set<String> changedConfigs = new LinkedHashSet<>();
        for (Map.Entry<String, List<String[]>> listed : listings.entrySet()) {
            String mixin = listed.getKey();
            byte[] bytes = files.read(mixin + ".class");
            Map<String, String> entries = refmaps.getOrDefault(mixin, Map.of());
            java.util.function.UnaryOperator<String> mapped = selector -> entries.getOrDefault(selector, selector);
            if (bytes == null || !namesMovedMethod(bytes, lookup, mapped)) continue;
            String newName = freeName(mixin + "RetromodMoved", taken);
            // A config plugin that keys on the mixin's name could apply the new mixin where it skipped the old one.
            String plugin = pluginJudgingByName(configs, listed.getValue(), classBytes, mixin, newName);
            if (plugin != null) {
                LOGGER.debug(RetromodLog.DETAIL, "Left the Mixin {} as it was: {}", mixin.replace('/', '.'), plugin);
                continue;
            }
            MixinRelocatedHandlers.Relocated relocated =
                    MixinRelocatedHandlers.relocate(bytes, lookup, host, links, newName, mapped, extended);
            if (relocated == null) continue;
            taken.add(newName + ".class");
            writes.put(mixin + ".class", relocated.oldClass());
            writes.put(newName + ".class", relocated.newClass());
            // The new mixin goes into each array that lists the old one, so it loads on the same sides.
            for (String[] listing : listed.getValue()) {
                JsonObject config = configs.get(listing[0]);
                String base = packageOf(config);
                config.getAsJsonArray(listing[1]).add(new JsonPrimitive(newName.substring(base.length()).replace('/', '.')));
                changedConfigs.add(listing[0]);
            }
            LOGGER.debug(RetromodLog.DETAIL, "Moved the Mixin hook(s) {} of {} into the new mixin {}, on the class that now holds "
                    + "their method", relocated.moved(), mixin.replace('/', '.'), newName.replace('/', '.'));
        }
        for (String name : changedConfigs) {
            String json = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(configs.get(name));
            writes.put(name, json.getBytes(StandardCharsets.UTF_8));
        }
        return writes;
    }

    /** Why the plugin of a config that lists the mixin may judge the new mixin unlike the old one, or null when none may. */
    private static String pluginJudgingByName(Map<String, JsonObject> configs, List<String[]> listings,
            java.util.function.Function<String, byte[]> classBytes, String mixin, String newName) {
        for (String[] listing : listings) {
            if (!(configs.get(listing[0]).get("plugin") instanceof JsonPrimitive plugin) || !plugin.isString()
                    || plugin.getAsString().isBlank()) {
                continue;
            }
            String reason = MixinPluginNames.whyNotAlike(classBytes, plugin.getAsString().trim(), mixin.replace('/', '.'),
                    newName.replace('/', '.'));
            if (reason != null) return reason;
        }
        return null;
    }

    /** Whether a class is a mixin naming, in some injector, a method the lookup has a move for on its target. */
    private static boolean namesMovedMethod(byte[] bytes, Lookup lookup, java.util.function.UnaryOperator<String> mapped) {
        ClassNode outline = new ClassNode();
        try {
            new ClassReader(bytes).accept(outline, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        } catch (RuntimeException unreadable) {
            return false;
        }
        String target = MixinRelocatedHandlers.soleTarget(outline);
        if (target == null) return false;
        for (var method : outline.methods) {
            for (String selector : MixinRelocatedHandlers.selectors(method)) {
                String member = MixinRelocatedHandlers.member(mapped.apply(selector), target);
                String otherOwner = MixinRelocatedHandlers.otherOwner(member);
                if (otherOwner != null) member = member.substring(otherOwner.length() + 2);
                int paren = member.indexOf('(');
                if (!lookup.movesOf(target, paren < 0 ? member : member.substring(0, paren)).isEmpty()) return true;
            }
        }
        return false;
    }

    /** Adds a refmap's entries by mixin class: the default mappings, which Mixin reads when no context names others. */
    private static void readRefmap(ModFiles files, String name, Map<String, Map<String, String>> into) throws IOException {
        JsonObject refmap = readJson(files, name);
        if (refmap == null || !(refmap.get("mappings") instanceof JsonObject mappings)) return;
        for (Map.Entry<String, JsonElement> mixin : mappings.entrySet()) {
            if (!mixin.getValue().isJsonObject()) continue;
            Map<String, String> entries = into.computeIfAbsent(mixin.getKey(), key -> new LinkedHashMap<>());
            for (Map.Entry<String, JsonElement> entry : mixin.getValue().getAsJsonObject().entrySet()) {
                if (entry.getValue().isJsonPrimitive()) entries.putIfAbsent(entry.getKey(), entry.getValue().getAsString());
            }
        }
    }

    private static String freeName(String wanted, Set<String> taken) {
        String name = wanted;
        for (int i = 2; taken.contains(name + ".class"); i++) name = wanted + i;
        return name;
    }

    /** The mixin configs a mod declares in its metadata, and every file named like one, as the class passes find them. */
    static Set<String> mixinConfigs(ModFiles files) throws IOException {
        Set<String> configs = new LinkedHashSet<>();
        Set<String> names = files.names();
        JsonObject fabric = readJson(files, "fabric.mod.json");
        if (fabric != null && fabric.get("mixins") instanceof JsonArray declared) {
            for (JsonElement entry : declared) {
                if (entry.isJsonPrimitive()) configs.add(entry.getAsString());
                if (entry.isJsonObject() && entry.getAsJsonObject().get("config") instanceof JsonPrimitive config) {
                    configs.add(config.getAsString());
                }
            }
        }
        JsonObject quilt = readJson(files, "quilt.mod.json");
        if (quilt != null && quilt.get("mixin") != null) {
            JsonElement declared = quilt.get("mixin");
            for (JsonElement entry : declared.isJsonArray() ? declared.getAsJsonArray() : List.of(declared)) {
                if (entry.isJsonPrimitive()) configs.add(entry.getAsString());
            }
        }
        for (String toml : List.of("META-INF/neoforge.mods.toml", "META-INF/mods.toml")) {
            byte[] bytes = files.read(toml);
            if (bytes == null || bytes.length > MAX_CONFIG) continue;
            Matcher matcher = TOML_CONFIG.matcher(new String(bytes, StandardCharsets.UTF_8));
            while (matcher.find()) configs.add(matcher.group(1));
        }
        byte[] manifest = files.read("META-INF/MANIFEST.MF");
        if (manifest != null && manifest.length <= MAX_CONFIG) {
            String listed = new Manifest(new ByteArrayInputStream(manifest)).getMainAttributes()
                    .getValue(new Attributes.Name("MixinConfigs"));
            if (listed != null) {
                for (String config : listed.split(",")) if (!config.isBlank()) configs.add(config.trim());
            }
        }
        for (String name : names) {
            if (looksLikeMixinConfig(name)) configs.add(name);
        }
        configs.removeIf(name -> !names.contains(name));
        return configs;
    }

    /** The naming rules the class passes use for mixin configs, outside the game's own assets and data. */
    static boolean looksLikeMixinConfig(String path) {
        if (!path.endsWith(".json") || path.startsWith("assets/") || path.startsWith("data/")) return false;
        String lower = path.toLowerCase(java.util.Locale.ROOT);
        if (lower.contains("refmap")) return false;
        String name = path.substring(path.lastIndexOf('/') + 1);
        return name.endsWith(".mixins.json") || name.endsWith("mixin.json") || name.startsWith("mixin.")
                || name.startsWith("mixins.") || (path.contains("mixins/") && name.contains("mixin"));
    }

    private static JsonObject readConfig(ModFiles files, String name) throws IOException {
        JsonObject config = readJson(files, name);
        return config != null && packageOf(config) != null ? config : null;
    }

    private static JsonObject readJson(ModFiles files, String name) throws IOException {
        byte[] bytes = files.read(name);
        if (bytes == null || bytes.length > MAX_CONFIG) return null;
        try {
            JsonElement parsed = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8));
            return parsed.isJsonObject() ? parsed.getAsJsonObject() : null;
        } catch (RuntimeException malformed) {
            return null;
        }
    }

    /** A config's package as an internal name prefix ending in a slash, or null when it names none. */
    private static String packageOf(JsonObject config) {
        if (!(config.get("package") instanceof JsonPrimitive value) || !value.isString() || value.getAsString().isBlank()) return null;
        return value.getAsString().replace('.', '/') + "/";
    }

    /** The single class a {@code @Mixin} annotation names, as {@code value} or {@code targets}, or null. */
    static String targetOf(AnnotationNode mixin) {
        List<String> targets = new ArrayList<>();
        for (int i = 0; mixin.values != null && i + 1 < mixin.values.size(); i += 2) {
            Object value = mixin.values.get(i + 1);
            if (!(value instanceof List<?> list)) continue;
            for (Object entry : list) {
                if (entry instanceof Type type) targets.add(type.getInternalName());
                if (entry instanceof String text) targets.add(text.replace('.', '/'));
            }
        }
        return targets.size() == 1 ? targets.get(0) : null;
    }

    static boolean isMixin(AnnotationNode annotation) {
        return MIXIN.equals(annotation.desc);
    }
}
