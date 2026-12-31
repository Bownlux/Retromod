/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import com.retromod.util.RetromodLog;
import com.retromod.util.ZipSecurity;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** Lets a Fabric mod keep extending or implementing a Minecraft type the host sealed after the mod was built. */
public final class SealedSupertypeUnsealer {

    private static final Logger LOGGER = LoggerFactory.getLogger("Retromod-Unseal");
    static final String CREATED_WIDENER = "retromod-unseal.accesswidener";
    private static final String MOD_JSON = "fabric.mod.json";

    private SealedSupertypeUnsealer() {}

    /** The text files a jar needs rewritten or added, by entry name, and the sealed types they open. */
    record Edit(Map<String, String> files, Set<String> sealed) {
        static final Edit NONE = new Edit(Map.of(), Set.of());
    }

    /**
     * Unseals what the classes directly under {@code jarRoot} need; nested jars are their own
     * roots. {@code hostClass} returns the host's class, or null when it has none.
     *
     * @return the sealed types that were unsealed
     */
    public static Set<String> unseal(Path jarRoot, Function<String, ClassNode> hostClass) throws IOException {
        Path modJson = jarRoot.resolve(MOD_JSON);
        if (!Files.isRegularFile(modJson)) return Set.of();
        SupertypeScan scan = new SupertypeScan(hostClass);
        try (var stream = Files.walk(jarRoot)) {
            for (Path file : stream.filter(p -> p.toString().endsWith(".class")).toList()) scan.add(Files.readAllBytes(file));
        }
        Path root = jarRoot.toAbsolutePath().normalize();
        Edit edit = edit(Files.readString(modJson, StandardCharsets.UTF_8), name -> readText(root, name), scan.needed(),
                String.valueOf(jarRoot.getFileName()));
        for (Map.Entry<String, String> file : edit.files().entrySet()) {
            Files.writeString(root.resolve(file.getKey()), file.getValue(), StandardCharsets.UTF_8);
        }
        return edit.sealed();
    }

    /** The host for an offline translation: the jars it reads as the host, else what the indexed game jar says is sealed. */
    public static Function<String, ClassNode> offlineHost(FuzzyMethodResolver gameJar) {
        return name -> {
            ClassNode host = ClassResourceInspector.read(name);
            if (host != null || gameJar == null || !gameJar.hasClass(name)) return host;
            // Only the --mc-jar has the class, as for a vanilla client with no --host-jar, so its index answers.
            ClassNode indexed = new ClassNode();
            indexed.name = name;
            List<String> permitted = gameJar.permittedSubclasses(name);
            if (!permitted.isEmpty()) indexed.permittedSubclasses = new ArrayList<>(permitted);
            return indexed;
        };
    }

    /** Unseals what a jar on disk needs on an official-namespace host, rewriting it only when something changed. Never fails the transform. */
    public static boolean applyToJar(Path jar, String targetMcVersion, Function<String, ClassNode> hostClass) {
        if (jar == null || !Files.isRegularFile(jar) || !RetromodVersion.isUnobfuscatedTarget(targetMcVersion)) return false;
        Path copy = null;
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            ZipEntry modJson = zip.getEntry(MOD_JSON);
            if (modJson == null) return false;
            // Only the supertypes are read, one class at a time, so a large jar is never held in memory.
            SupertypeScan scan = new SupertypeScan(hostClass);
            for (Enumeration<? extends ZipEntry> entries = zip.entries(); entries.hasMoreElements(); ) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory() || !entry.getName().endsWith(".class")) continue;
                try (InputStream in = zip.getInputStream(entry)) {
                    scan.add(ZipSecurity.safeReadAllBytes(in, ZipSecurity.MAX_CLASS_ENTRY_SIZE));
                }
            }
            Edit edit = edit(text(zip, modJson), name -> text(zip, zip.getEntry(name)), scan.needed(), String.valueOf(jar.getFileName()));
            if (edit.files().isEmpty()) return false;
            copy = Files.createTempFile(jar.toAbsolutePath().getParent(), "." + jar.getFileName(), ".tmp");
            try (OutputStream out = Files.newOutputStream(copy); ZipOutputStream zipOut = new ZipOutputStream(out)) {
                Set<String> written = new HashSet<>();
                for (Enumeration<? extends ZipEntry> entries = zip.entries(); entries.hasMoreElements(); ) {
                    ZipEntry entry = entries.nextElement();
                    if (!written.add(entry.getName())) continue;
                    zipOut.putNextEntry(new ZipEntry(entry.getName()));
                    String replaced = edit.files().get(entry.getName());
                    if (replaced != null) {
                        zipOut.write(replaced.getBytes(StandardCharsets.UTF_8));
                    } else if (!entry.isDirectory()) {
                        try (InputStream in = zip.getInputStream(entry)) {
                            in.transferTo(zipOut);
                        }
                    }
                    zipOut.closeEntry();
                }
                writeAdded(zipOut, edit, written);
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Could not unseal Minecraft types for {}: {}", jar.getFileName(), e.toString());
            deleteQuietly(copy);
            return false;
        }
        try {
            Files.move(copy, jar, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            LOGGER.warn("Could not unseal Minecraft types for {}: {}", jar.getFileName(), e.toString());
            deleteQuietly(copy);
            return false;
        }
    }

    /** The same for a jar held in memory, such as a nested jar; the same bytes when nothing changed. */
    public static byte[] applyToJarBytes(byte[] jar, String targetMcVersion, Function<String, ClassNode> hostClass) {
        if (jar == null || !RetromodVersion.isUnobfuscatedTarget(targetMcVersion)) return jar;
        try {
            // Each entry keeps its place, directories included, so a manifest that came first stays first.
            Map<String, byte[]> entries = new LinkedHashMap<>();
            SupertypeScan scan = new SupertypeScan(hostClass);
            try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(jar))) {
                for (ZipEntry entry; (entry = in.getNextEntry()) != null; ) {
                    if (entries.containsKey(entry.getName())) continue;
                    byte[] bytes = entry.isDirectory() ? null : ZipSecurity.safeReadAllBytes(in);
                    entries.put(entry.getName(), bytes);
                    if (bytes != null && entry.getName().endsWith(".class")) scan.add(bytes);
                }
            }
            byte[] modJson = entries.get(MOD_JSON);
            if (modJson == null) return jar;
            Edit edit = edit(new String(modJson, StandardCharsets.UTF_8), name -> {
                byte[] bytes = entries.get(name);
                return bytes == null ? null : new String(bytes, StandardCharsets.UTF_8);
            }, scan.needed(), "a nested jar");
            if (edit.files().isEmpty()) return jar;
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(jar.length + 512);
            try (ZipOutputStream out = new ZipOutputStream(bytes)) {
                for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                    out.putNextEntry(new ZipEntry(entry.getKey()));
                    String replaced = edit.files().get(entry.getKey());
                    if (replaced != null) {
                        out.write(replaced.getBytes(StandardCharsets.UTF_8));
                    } else if (entry.getValue() != null) {
                        out.write(entry.getValue());
                    }
                    out.closeEntry();
                }
                writeAdded(out, edit, entries.keySet());
            }
            return bytes.toByteArray();
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Could not unseal Minecraft types for a nested jar: {}", e.toString());
            return jar;
        }
    }

    /** What to write so Fabric opens {@code sealed}: entries in the jar's own widener, or a new widener fabric.mod.json names. */
    static Edit edit(String modJson, Function<String, String> readText, Set<String> sealed, String jarName) {
        if (sealed.isEmpty()) return Edit.NONE;
        JsonObject mod = JsonParser.parseString(modJson).getAsJsonObject();
        String declared = mod.has("accessWidener") && mod.get("accessWidener").isJsonPrimitive()
                ? mod.get("accessWidener").getAsString() : null;
        // The widener is read and rewritten under its entry name, so "./x.accesswidener" edits x.accesswidener.
        String widener = declared == null ? null : entryName(declared);
        if (declared != null && widener == null) {
            LOGGER.warn("Not unsealing {} for {}: its access widener path {} leaves the jar", sealed, jarName, declared);
            return Edit.NONE;
        }
        String content = widener == null ? null : readText.apply(widener);
        if (content != null) {
            if (!content.startsWith("accessWidener") && !content.startsWith("classTweaker")) return Edit.NONE;
            // Fabric reads every widener in the host's namespace, so the entries can only join an official one.
            if (!content.lines().findFirst().orElse("").trim().endsWith("official")) {
                LOGGER.warn("Not unsealing {} for {}: its access widener is not in the official namespace", sealed, jarName);
                return Edit.NONE;
            }
            // A jar translated before already carries some of the entries.
            Set<String> missing = new TreeSet<>(sealed);
            missing.removeAll(extendableClasses(content));
            if (missing.isEmpty()) return Edit.NONE;
            log(missing, jarName);
            return new Edit(Map.of(widener, content.stripTrailing() + "\n" + entries(missing)), missing);
        }
        // A jar without a widener, or whose declared one is missing, gets one of its own.
        mod.addProperty("accessWidener", CREATED_WIDENER);
        Gson gson = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
        log(sealed, jarName);
        return new Edit(Map.of(CREATED_WIDENER, "accessWidener\tv2\tofficial\n" + entries(sealed), MOD_JSON, gson.toJson(mod)), sealed);
    }

    /** Minecraft supertypes the scanned classes extend or implement that the host seals without listing them. */
    static final class SupertypeScan {
        private final Function<String, ClassNode> hostClass;
        // An empty list stands for "not sealed or not on the host", so it is cached too.
        private final Map<String, List<String>> permitted = new HashMap<>();
        private final Set<String> needed = new TreeSet<>();

        SupertypeScan(Function<String, ClassNode> hostClass) {
            this.hostClass = hostClass;
        }

        void add(byte[] classBytes) {
            ClassReader reader = new ClassReader(classBytes);
            List<String> supertypes = new ArrayList<>(List.of(reader.getInterfaces()));
            if (reader.getSuperName() != null) supertypes.add(reader.getSuperName());
            for (String type : supertypes) {
                if (!type.startsWith("net/minecraft/") && !type.startsWith("com/mojang/")) continue;
                List<String> allowed = permitted.computeIfAbsent(type, name -> {
                    ClassNode host = hostClass.apply(name);
                    return host == null || host.permittedSubclasses == null ? List.of() : host.permittedSubclasses;
                });
                // An unlisted class fails to load with "Failed listed permitted subclass check", as a mod's own Holder does from 26.2.
                if (!allowed.isEmpty() && !allowed.contains(reader.getClassName())) needed.add(type);
            }
        }

        Set<String> needed() {
            return needed;
        }
    }

    // Fabric's extendable entry drops a class's PermittedSubclasses, so any class may extend or implement it again.
    private static String entries(Set<String> types) {
        StringBuilder out = new StringBuilder();
        for (String type : types) out.append("extendable\tclass\t").append(type).append('\n');
        return out.toString();
    }

    /** The classes a widener already makes extendable, transitively or not. */
    private static Set<String> extendableClasses(String content) {
        Set<String> classes = new HashSet<>();
        for (String line : content.lines().toList()) {
            int hash = line.indexOf('#');
            String[] parts = (hash < 0 ? line : line.substring(0, hash)).trim().split("\\s+");
            if (parts.length == 3 && parts[0].endsWith("extendable") && parts[1].equals("class")) classes.add(parts[2]);
        }
        return classes;
    }

    // The created widener and an edited fabric.mod.json are new entries only when the jar lacked them.
    private static void writeAdded(ZipOutputStream out, Edit edit, Set<String> present) throws IOException {
        for (Map.Entry<String, String> file : edit.files().entrySet()) {
            if (present.contains(file.getKey())) continue;
            out.putNextEntry(new ZipEntry(file.getKey()));
            out.write(file.getValue().getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
    }

    private static void log(Set<String> sealed, String jarName) {
        LOGGER.debug(RetromodLog.DETAIL, "Unsealed {} for {}, which the host sealed after the mod was built", sealed, jarName);
    }

    /** A declared path as a jar entry name, without a leading slash or "." and ".." parts; null when it leaves the jar. */
    static String entryName(String declared) {
        ArrayDeque<String> parts = new ArrayDeque<>();
        for (String part : declared.split("/")) {
            if (part.isEmpty() || part.equals(".")) continue;
            if (!part.equals("..")) {
                parts.addLast(part);
            } else if (parts.pollLast() == null) {
                return null;
            }
        }
        return parts.isEmpty() ? null : String.join("/", parts);
    }

    /** A file of the extracted jar, or null when it is missing or would lie outside the jar. */
    private static String readText(Path root, String name) {
        Path file = root.resolve(name).normalize();
        if (!file.startsWith(root) || !Files.isRegularFile(file)) return null;
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    private static String text(ZipFile zip, ZipEntry entry) {
        if (entry == null || entry.isDirectory()) return null;
        try (InputStream in = zip.getInputStream(entry)) {
            return new String(ZipSecurity.safeReadAllBytes(in), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    private static void deleteQuietly(Path file) {
        if (file == null) return;
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
            // A leftover temporary file does no harm.
        }
    }
}
