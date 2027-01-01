/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux
 */
package com.retromod.core;

import com.retromod.embedder.ModVersionInfo;
import com.retromod.util.JsonSecurity;
import com.retromod.util.RetromodLog;
import com.retromod.util.ZipSecurity;
import com.google.gson.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import java.util.jar.*;
import java.util.zip.*;

/** Detects which Minecraft version a mod was built for, from its metadata. */
public class ModVersionDetector {

    private static final org.slf4j.Logger LOGGER =
            org.slf4j.LoggerFactory.getLogger("Retromod-Detector");
    private static final Gson GSON = new GsonBuilder().create();
    private static final int MAX_ARCHIVE_ENTRIES = 100_000;
    private static final long MAX_METADATA_SIZE = 2L * 1024 * 1024;

    /** Splits a TOML file before each array-of-tables header, which is how these files are shaped. */
    private static final java.util.regex.Pattern TABLE_HEADER_SPLIT =
            java.util.regex.Pattern.compile("(?m)^(?=[ \\t]*\\[\\[)");
    /**
     * Matches only at the start of a chunk, so it cannot scan forward. The Forge MDK template
     * writes the header as {@code [[mods]] #mandatory}, and TOML allows that trailing comment.
     */
    private static final java.util.regex.Pattern MODS_HEADER =
            java.util.regex.Pattern.compile("[ \\t]*\\[\\[mods]][ \\t]*(?:#[^\\r\\n]*)?(\\R|$)");
    /** Splits before each dependency header, spaced or quoted too: the loader skips [["dependencies.x"]], yet its ranges say what the mod was built for. */
    private static final java.util.regex.Pattern DEPENDENCY_BLOCK_SPLIT =
            java.util.regex.Pattern.compile("(?=\\[\\[[ \\t]*[\"']?dependencies[\"']?[ \\t]*\\.)");

    /** No real Minecraft or mod version is longer than this. */
    private static final int MAX_VERSION_LENGTH = 64;
    /** No real Minecraft or loader version component has this many digits. */
    private static final int MAX_VERSION_COMPONENT_DIGITS = 6;
    /** NeoForge's own numbering starts at 20.2, for Minecraft 1.20.2. */
    private static final int FIRST_NEOFORGE_MAJOR = 20;
    /** From Minecraft 26 the version dropped its 1. prefix, so the numbers line up directly. */
    private static final int FIRST_UNPREFIXED_MC_MAJOR = 26;
    /**
     * Forge's own major numbers for every Minecraft version Retromod supports sit at or above this,
     * so a loader bound this high is Forge numbering and names no Minecraft version.
     */
    private static final int FORGE_NUMBERING_FLOOR = 40;
    private static final long MAX_CLASS_SCAN_SIZE = ZipSecurity.DEFAULT_MAX_TOTAL_SIZE;
    private static final int MAX_JSON_DEPTH = 256;
    /** The 1.12 {@code @Mod} annotation; 1.13 kept the name but replaced {@code modid} with {@code value}. */
    private static final String LEGACY_MOD_ANNOTATION = "Lnet/minecraftforge/fml/common/Mod;";

    /** Whether to scan class bytes for packages and loader APIs, which only the shim choice needs. */
    private final boolean scanClasses;
    /** The loader whose metadata wins in a jar built for several loaders, or null for the default. */
    private final String preferredLoader;
    /** The preference of detectors built without one: the running loader, or the CLI's --target-loader. */
    private static volatile String defaultPreferredLoader;

    public ModVersionDetector() {
        this(true, null);
    }

    private ModVersionDetector(boolean scanClasses, String preferredLoader) {
        this.scanClasses = scanClasses;
        this.preferredLoader = preferredLoader;
    }

    /** A detector that reads only the declared version and mod id, skipping the scan of every class. */
    public static ModVersionDetector metadataOnly() {
        return new ModVersionDetector(false, null);
    }

    /** This detector, reading {@code loader}'s metadata first when a jar carries several loaders'. */
    public ModVersionDetector preferring(String loader) {
        return new ModVersionDetector(scanClasses, loaderName(loader));
    }

    /** Sets the preference of every detector built without one; null restores the usual order. */
    public static void setDefaultPreferredLoader(String loader) {
        defaultPreferredLoader = loaderName(loader);
    }

    /** The loader every detector prefers when built without one, as the CLI's --target-loader set it, or null. */
    public static String defaultPreferredLoader() {
        return defaultPreferredLoader;
    }

    /** A known loader name in lower case, or null. */
    private static String loaderName(String loader) {
        if (loader == null) return null;
        String name = loader.trim().toLowerCase(Locale.ROOT);
        return switch (name) {
            case "fabric", "quilt", "forge", "neoforge" -> name;
            default -> null;
        };
    }

    public ModVersionInfo detectVersion(Path modJarPath) throws IOException {
        try (JarFile jar = new JarFile(modJarPath.toFile())) {
            if (jar.size() > MAX_ARCHIVE_ENTRIES) {
                throw new IOException("Mod archive has too many entries: " + jar.size());
            }
            validateArchiveEntries(jar);
            // A jar built for several loaders carries each one's metadata, and the loader that
            // runs it reads only its own, so translation follows that file.
            String metadata = chosenMetadata(jar);
            // 1.12 Forge did not require mcmod.info: FML read the id from @Mod and the mod filled
            // its metadata in code.
            if (metadata == null) return parseLegacyModAnnotation(jar);
            JarEntry entry = jar.getJarEntry(metadata);
            return switch (metadata) {
                case QUILT_JSON -> parseQuiltMod(jar, entry);
                case FABRIC_JSON -> parseFabricMod(jar, entry);
                case ForgeTomlChoice.NEOFORGE_TOML -> parseNeoForgeMod(jar, entry);
                case ForgeTomlChoice.FORGE_TOML -> parseForgeMod(jar, entry);
                default -> parseLegacyForgeMod(jar, entry);
            };
        }
    }

    private static final String QUILT_JSON = "quilt.mod.json";
    private static final String FABRIC_JSON = "fabric.mod.json";
    private static final String LEGACY_FORGE_INFO = "mcmod.info";

    /** The metadata file this detector reads in a jar: the preferred loader's when the jar has it, else the usual order's. */
    private String chosenMetadata(JarFile jar) throws IOException {
        String preferred = preferredMetadata(jar);
        if (preferred != null) return preferred;
        if (jar.getJarEntry(QUILT_JSON) != null) return QUILT_JSON;
        if (jar.getJarEntry(FABRIC_JSON) != null) return FABRIC_JSON;
        if (jar.getJarEntry(ForgeTomlChoice.NEOFORGE_TOML) != null
                && ForgeTomlChoice.NEOFORGE_TOML.equals(ForgeTomlChoice.metadataEntry(jar))) {
            return ForgeTomlChoice.NEOFORGE_TOML;
        }
        if (jar.getJarEntry(ForgeTomlChoice.FORGE_TOML) != null) return ForgeTomlChoice.FORGE_TOML;
        return jar.getJarEntry(LEGACY_FORGE_INFO) != null ? LEGACY_FORGE_INFO : null;
    }

    /** The preferred loader's metadata file when the jar carries it, or null to use the usual order. */
    private String preferredMetadata(JarFile jar) throws IOException {
        String loader = preferredLoader != null ? preferredLoader : defaultPreferredLoader;
        if (loader == null) return null;
        switch (loader) {
            case "quilt":
                return jar.getJarEntry(QUILT_JSON) != null ? QUILT_JSON : null;
            case "fabric":
                return jar.getJarEntry(FABRIC_JSON) != null ? FABRIC_JSON : null;
            default: {
                // Forge and NeoForge: a jar with both tomls is read the way the usual order reads
                // it, by its code; Forge itself reads only mods.toml.
                boolean neo = jar.getJarEntry(ForgeTomlChoice.NEOFORGE_TOML) != null;
                boolean forge = jar.getJarEntry(ForgeTomlChoice.FORGE_TOML) != null;
                boolean readNeo = neo && (!forge || ("neoforge".equals(loader)
                        && ForgeTomlChoice.NEOFORGE_TOML.equals(ForgeTomlChoice.metadataEntry(jar))));
                if (readNeo) return ForgeTomlChoice.NEOFORGE_TOML;
                if (forge) return ForgeTomlChoice.FORGE_TOML;
                return jar.getJarEntry(LEGACY_FORGE_INFO) != null ? LEGACY_FORGE_INFO : null;
            }
        }
    }

    private ModVersionInfo parseFabricMod(JarFile jar, JarEntry entry) throws IOException {
        String metadata = readJsonMetadata(jar, entry, "fabric.mod.json");
        JsonObject json = parseJsonObject(metadata, "fabric.mod.json");

        String modId = json.has("id") ? json.get("id").getAsString() : "unknown";
        String modVersion = json.has("version") ? json.get("version").getAsString() : "unknown";
        String targetMcVersion = fabricBuildInsideRange(Path.of(jar.getName()), fabricMinecraftConstraints(json),
                extractFabricMcVersion(json));
        String fabricApiVersion = extractFabricApiVersion(json);

        Set<String> packages = scanModPackages(jar, modId);
        Set<String> apiDeps = scanApiDependencies(jar);
        boolean usesRemoved = checkForRemovedApis(apiDeps);
            
        return new ModVersionInfo(
            modId,
            modVersion,
            targetMcVersion,
            "fabric",
            fabricApiVersion,
            packages,
            apiDeps,
            usesRemoved
        );
    }

    private ModVersionInfo parseQuiltMod(JarFile jar, JarEntry entry) throws IOException {
        String metadata = readJsonMetadata(jar, entry, "quilt.mod.json");
        String declaredMcVersion = QuiltMetadataCompat.readMinecraftVersion(
                metadata.getBytes(StandardCharsets.UTF_8));

        JsonObject root = parseJsonObject(metadata, "quilt.mod.json");
        if (root == null || !root.has("quilt_loader")
                || !root.get("quilt_loader").isJsonObject()) {
            throw new IOException("quilt.mod.json has no quilt_loader object");
        }

        JsonObject loader = root.getAsJsonObject("quilt_loader");
        String modId = primitiveString(loader.get("id"), "unknown");
        String modVersion = primitiveString(loader.get("version"), "unknown");
        String loaderVersion = quiltDependencyVersion(loader.get("depends"), "quilt_loader");
        String targetMcVersion = declaredMcVersion != null
                ? fabricBuildInsideRange(Path.of(jar.getName()), List.of(declaredMcVersion),
                        parseFabricVersionRange(declaredMcVersion))
                : null;

        Set<String> packages = scanModPackages(jar, modId);
        Set<String> apiDeps = scanApiDependencies(jar);
        return new ModVersionInfo(
            modId,
            modVersion,
            targetMcVersion,
            "quilt",
            loaderVersion,
            packages,
            apiDeps,
            checkForRemovedApis(apiDeps)
        );
    }

    private static String primitiveString(JsonElement value, String fallback) {
        return value != null && value.isJsonPrimitive()
                ? value.getAsString() : fallback;
    }

    private static String quiltDependencyVersion(JsonElement dependencies, String dependencyId) {
        if (dependencies == null || !dependencies.isJsonArray()) return null;
        for (JsonElement element : dependencies.getAsJsonArray()) {
            if (element.isJsonArray()) {
                String nested = quiltDependencyVersion(element, dependencyId);
                if (nested != null) return nested;
                continue;
            }
            if (!element.isJsonObject()) continue;
            JsonObject dependency = element.getAsJsonObject();
            if (!dependencyId.equals(primitiveString(dependency.get("id"), null))) continue;
            JsonElement versions = dependency.get("versions");
            if (versions != null && versions.isJsonPrimitive()) {
                return versions.getAsString();
            }
        }
        return null;
    }
    
    private String extractFabricMcVersion(JsonObject json) {
        if (!json.has("depends")) return null;

        JsonObject depends = json.getAsJsonObject("depends");

        if (depends.has("minecraft")) {
            JsonElement mc = depends.get("minecraft");
            if (mc.isJsonPrimitive()) {
                return parseFabricVersionRange(mc.getAsString());
            } else if (mc.isJsonArray()) {
                // Fabric accepts the mod when any entry matches, so the newest entry is what its code was
                // last built for. The first entry made a mod for 26.1 to 26.3 look like a 26.1 mod on 26.3.
                return newestFabricVersion(mc.getAsJsonArray());
            }
        }

        return null;
    }

    /** The minecraft constraints of a fabric.mod.json, one per entry of a list, or none. */
    private static List<String> fabricMinecraftConstraints(JsonObject json) {
        JsonElement depends = json.get("depends");
        JsonElement minecraft = depends != null && depends.isJsonObject() ? depends.getAsJsonObject().get("minecraft") : null;
        List<String> constraints = new ArrayList<>();
        if (minecraft != null && minecraft.isJsonPrimitive()) {
            constraints.add(minecraft.getAsString());
        } else if (minecraft != null && minecraft.isJsonArray()) {
            for (JsonElement entry : minecraft.getAsJsonArray()) {
                if (!entry.isJsonPrimitive() || !entry.getAsJsonPrimitive().isString()) return List.of();
                constraints.add(entry.getAsString());
            }
        }
        return constraints;
    }

    /** The newest version named by the ranges in a Fabric dependency array, or null when none is a string. */
    private String newestFabricVersion(JsonArray ranges) {
        String newest = null;
        for (JsonElement range : ranges) {
            if (!range.isJsonPrimitive() || !range.getAsJsonPrimitive().isString()) continue;
            String version = parseFabricVersionRange(range.getAsString());
            if (newest == null || RetromodVersion.mcVersionExceeds(version, newest)) newest = version;
        }
        return newest;
    }

    /** Pulls the target version out of a Fabric range like ">=1.21", "~1.21.1", "1.21.x", ">=1.21 <1.22". */
    private String parseFabricVersionRange(String range) {
        String version = range
            .replaceAll("[>=<~^]", "")
            .replaceAll("x", "0")
            .trim();

        if (version.contains(" ")) {
            version = version.split(" ")[0];
        }

        // A trailing hyphen ("~1.21.11-") is Fabric's marker for "prereleases included". Kept,
        // it made the version unknown to the shim registry, so the CLI and AOT paths applied no
        // version chain at all (#281, Hold My Items).
        while (version.endsWith("-")) {
            version = version.substring(0, version.length() - 1);
        }

        return version;
    }

    private String extractFabricApiVersion(JsonObject json) {
        if (!json.has("depends")) return null;

        JsonObject depends = json.getAsJsonObject("depends");

        if (depends.has("fabricloader")) {
            JsonElement loader = depends.get("fabricloader");
            if (loader.isJsonPrimitive()) {
                return parseFabricVersionRange(loader.getAsString());
            }
        }

        if (depends.has("fabric-api")) {
            JsonElement api = depends.get("fabric-api");
            if (api.isJsonPrimitive()) {
                return parseFabricVersionRange(api.getAsString());
            }
        }

        return null;
    }

    private ModVersionInfo parseForgeMod(JarFile jar, JarEntry entry) throws IOException {
        String tomlContent = readMetadata(jar, entry);

        Map<String, String> toml = parseSimpleToml(
            new BufferedReader(new java.io.StringReader(tomlContent)));

        String modId = extractPrimaryModValue(tomlContent, "modId",
                toml.getOrDefault("modId", "unknown"));
        String modVersion = extractPrimaryModValue(tomlContent, "version",
                toml.getOrDefault("version", "unknown"));
        String mcVersion = builtVersionFromToml(jar, tomlContent);
        if (mcVersion == null) {
            mcVersion = inferMcVersionFromModVersion(modVersion);
        }
        if (mcVersion == null) {
            mcVersion = inferMcVersionFromManifest(jar);
        }
        if (mcVersion == null) {
            mcVersion = inferMcVersionFromNameOrForgeFloor(jar.getName(), tomlContent);
        }
        mcVersion = hostVersionWhenLoaderAccepts(mcVersion, "forge");
        String forgeVersion = toml.get("forge");

        Set<String> packages = scanModPackages(jar, modId);
        Set<String> apiDeps = scanApiDependencies(jar);

        return new ModVersionInfo(
            modId,
            modVersion,
            mcVersion,
            "forge",
            forgeVersion,
            packages,
            apiDeps,
            checkForRemovedApis(apiDeps)
        );
    }
    
    private ModVersionInfo parseLegacyForgeMod(JarFile jar, JarEntry entry) throws IOException {
        String content = readJsonMetadata(jar, entry, "mcmod.info");
        JsonArray array;
        try {
            array = mcmodEntries(content);
        } catch (MalformedMcmodInfoException malformed) {
            // FML 1.12 skipped an mcmod.info it could not parse and loaded the mod anyway.
            LOGGER.warn("The mcmod.info in {} is not valid JSON ({}), so Retromod reads its mod id and Minecraft "
                    + "version from the text instead.", Path.of(jar.getName()).getFileName(), malformed.getMessage());
            return parseLenientLegacyForgeMod(jar, content);
        }
        if (array.isEmpty() || !array.get(0).isJsonObject()) return null;

        JsonObject first = array.get(0).getAsJsonObject();

        String modId = first.has("modid") ? first.get("modid").getAsString() : "unknown";
        String modVersion = first.has("version") ? first.get("version").getAsString() : "unknown";
        String mcVersion = first.has("mcversion") ? first.get("mcversion").getAsString() : null;
        return legacyForgeInfo(jar, modId, modVersion, mcVersion);
    }

    /** The first mod id, version and Minecraft version written in a broken mcmod.info; without an id, the {@code @Mod} annotation. */
    private ModVersionInfo parseLenientLegacyForgeMod(JarFile jar, String content) throws IOException {
        String modId = firstJsonString(content, "modid");
        if (modId == null) return parseLegacyModAnnotation(jar);
        String modVersion = firstJsonString(content, "version");
        return legacyForgeInfo(jar, modId, modVersion == null ? "unknown" : modVersion, firstJsonString(content, "mcversion"));
    }

    /** The value of the first {@code "key": "value"} pair in text that is not valid JSON, or null. */
    private static String firstJsonString(String content, String key) {
        java.util.regex.Matcher value = java.util.regex.Pattern
                .compile("\"" + key + "\"\\s*:\\s*\"([^\"]+)\"").matcher(content);
        return value.find() ? value.group(1) : null;
    }

    private ModVersionInfo legacyForgeInfo(JarFile jar, String modId, String modVersion, String mcVersion)
            throws IOException {
        Set<String> packages = scanModPackages(jar, modId);
        Set<String> apiDeps = scanApiDependencies(jar);
            
        return new ModVersionInfo(
            modId,
            modVersion,
            mcVersion,
            "forge",
            null,
            packages,
            apiDeps,
            checkForRemovedApis(apiDeps)
        );
    }
    
    /** The mod entries of an mcmod.info, whichever of its three shapes the file uses. */
    private static JsonArray mcmodEntries(String content) throws IOException {
        validateJsonDepth(content, "mcmod.info");
        JsonElement root;
        try {
            root = GSON.fromJson(content, JsonElement.class);
        } catch (JsonParseException | IllegalStateException e) {
            throw new MalformedMcmodInfoException("Could not parse mcmod.info: " + e.getMessage(), e);
        }
        if (root == null) throw new MalformedMcmodInfoException("mcmod.info root is missing", null);
        // Most files are a bare array.
        if (root.isJsonArray()) return root.getAsJsonArray();
        // The version 2 format wraps the array as {"modListVersion": 2, "modList": [...]}, which
        // AbyssalCraft ships. A few files hold a single object.
        if (root.isJsonObject()) {
            JsonObject object = root.getAsJsonObject();
            if (object.get("modList") instanceof JsonArray list) return list;
            JsonArray single = new JsonArray();
            single.add(object);
            return single;
        }
        throw new MalformedMcmodInfoException("mcmod.info is neither a list nor an object", null);
    }

    /** An mcmod.info that is not readable JSON, which FML 1.12 skipped rather than refusing the mod. */
    private static final class MalformedMcmodInfoException extends IOException {
        MalformedMcmodInfoException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /** A 1.12 Forge mod without mcmod.info, read from its {@code @Mod} annotation. */
    private ModVersionInfo parseLegacyModAnnotation(JarFile jar) throws IOException {
        long remainingBytes = MAX_CLASS_SCAN_SIZE;
        Enumeration<JarEntry> entries = jar.entries();
        while (entries.hasMoreElements() && remainingBytes > 0) {
            JarEntry entry = entries.nextElement();
            String name = ZipSecurity.safeEntryName(entry.getName());
            if (!name.endsWith(".class")) continue;
            byte[] bytes;
            try (InputStream input = jar.getInputStream(entry)) {
                bytes = ZipSecurity.safeReadAllBytes(input,
                        Math.min(ZipSecurity.DEFAULT_MAX_ENTRY_SIZE, remainingBytes));
            }
            remainingBytes -= bytes.length;
            // Only parse a class whose constant pool names the annotation.
            if (!new String(bytes, StandardCharsets.ISO_8859_1).contains(LEGACY_MOD_ANNOTATION)) continue;
            // The 1.12 annotation names the mod with modid, which 1.13 replaced with value, so a
            // modern mod that lost its toml is never read as an old one.
            Map<String, String> mod = legacyModAnnotation(bytes);
            String modId = mod.get("modid");
            if (modId == null || modId.isBlank()) continue;
            // The Minecraft version is the lower bound of acceptedMinecraftVersions, or unknown
            // when the annotation has none.
            String accepted = mod.get("acceptedMinecraftVersions");
            String mcVersion = accepted == null || accepted.isBlank() ? null
                    : parseMavenVersionRange(accepted);
            Set<String> packages = scanModPackages(jar, modId);
            Set<String> apiDeps = scanApiDependencies(jar);
            return new ModVersionInfo(modId, mod.getOrDefault("version", "unknown"), mcVersion,
                    "forge", null, packages, apiDeps, checkForRemovedApis(apiDeps));
        }
        return null;
    }

    /** The string values of a class's 1.12 {@code @Mod} annotation, or an empty map. */
    private static Map<String, String> legacyModAnnotation(byte[] classBytes) {
        Map<String, String> values = new HashMap<>();
        try {
            new org.objectweb.asm.ClassReader(classBytes).accept(
                    new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
                @Override
                public org.objectweb.asm.AnnotationVisitor visitAnnotation(String desc, boolean visible) {
                    if (!LEGACY_MOD_ANNOTATION.equals(desc)) return null;
                    return new org.objectweb.asm.AnnotationVisitor(org.objectweb.asm.Opcodes.ASM9) {
                        @Override
                        public void visit(String key, Object value) {
                            if (value instanceof String text) values.put(key, text);
                        }
                    };
                }
            }, org.objectweb.asm.ClassReader.SKIP_CODE | org.objectweb.asm.ClassReader.SKIP_DEBUG
                    | org.objectweb.asm.ClassReader.SKIP_FRAMES);
        } catch (RuntimeException malformed) {
            return Map.of();
        }
        return values;
    }

    private ModVersionInfo parseNeoForgeMod(JarFile jar, JarEntry entry) throws IOException {
        String tomlContent = readMetadata(jar, entry);

        Map<String, String> toml = parseSimpleToml(
            new BufferedReader(new java.io.StringReader(tomlContent)));

        String modId = extractPrimaryModValue(tomlContent, "modId",
                toml.getOrDefault("modId", "unknown"));
        String modVersion = extractPrimaryModValue(tomlContent, "version",
                toml.getOrDefault("version", "unknown"));
        String mcVersion = builtVersionFromToml(jar, tomlContent);
        if (mcVersion == null) {
            mcVersion = inferMcVersionFromModVersion(modVersion);
        }
        if (mcVersion == null) {
            mcVersion = inferMcVersionFromManifest(jar, false);
        }
        if (mcVersion == null) {
            // A 26.x NeoForge range names the Minecraft version in its leading numbers, so it beats a guess
            // from the manifest's Implementation-Version, which is the mod's own: Jade 26.3.5 for 26.3
            // declares only [26.3-beta, ).
            mcVersion = unprefixedNeoForgeRange(tomlContent);
        }
        if (mcVersion == null) {
            mcVersion = inferMcVersionFromManifest(jar, true);
        }
        if (mcVersion == null) {
            mcVersion = inferMcVersionFromNeoForgeRange(tomlContent);
        }
        if (mcVersion == null) {
            // NeoForge's loaderVersion counts FML releases, so only the file name is left.
            mcVersion = inferMcVersionFromFileName(jar.getName(), null);
        }
        mcVersion = hostVersionWhenLoaderAccepts(mcVersion, "neoforge");
        String neoforgeVersion = toml.get("neoforge");

        Set<String> packages = scanModPackages(jar, modId);
        Set<String> apiDeps = scanApiDependencies(jar);

        return new ModVersionInfo(
            modId,
            modVersion,
            mcVersion,
            "neoforge",
            neoforgeVersion,
            packages,
            apiDeps,
            checkForRemovedApis(apiDeps)
        );
    }

    /**
     * The older release each loader accepts as its host's own, by host version. Read from the support
     * matrix in each loader's own jar: Forge 52 and newer on 1.21.1, NeoForge's loader 4 to 8 on 1.21.1,
     * and NeoForge's loader 9 and newer on 1.21.8.
     */
    private static final Map<String, Map<String, String>> LOADER_ACCEPTED_RELEASE = Map.of(
            "forge", Map.of("1.21.1", "1.21"),
            "neoforge", Map.of("1.21.1", "1.21", "1.21.8", "1.21.7"));

    /** The host version when the host's own loader runs a mod built for {@code version} as one of its own, else {@code version}. */
    private String hostVersionWhenLoaderAccepts(String version, String modLoader) {
        String host = RetromodVersion.TARGET_MC_VERSION;
        // Only the loader that runs the jar vouches for it. A Forge jar on NeoForge still needs translating.
        String hostLoader = preferredLoader != null ? preferredLoader : defaultPreferredLoader;
        if (version == null || host == null || !modLoader.equals(hostLoader)) return version;
        String accepted = LOADER_ACCEPTED_RELEASE.get(modLoader).get(host);
        try {
            // 1.21.0, as a NeoForge 21.0 floor reads, is the same release as 1.21.
            if (accepted == null || RetromodVersion.compareMcVersions(version, accepted) != 0) return version;
        } catch (NumberFormatException unreadable) {
            return version;
        }
        LOGGER.debug(RetromodLog.DETAIL, "{} {} accepts mods built for Minecraft {} as its own, so this one "
                + "needs no translation", modLoader, host, version);
        return host;
    }

    private String readMetadata(JarFile jar, JarEntry entry) throws IOException {
        try (InputStream input = jar.getInputStream(entry)) {
            return new String(ZipSecurity.safeReadAllBytes(input, MAX_METADATA_SIZE),
                    StandardCharsets.UTF_8);
        }
    }

    private String readJsonMetadata(JarFile jar, JarEntry entry, String name)
            throws IOException {
        try (InputStream input = jar.getInputStream(entry)) {
            return JsonSecurity.readUtf8(input, MAX_METADATA_SIZE,
                    MAX_JSON_DEPTH, name);
        }
    }

    private static void validateArchiveEntries(JarFile jar) throws IOException {
        Set<String> names = new HashSet<>();
        Enumeration<JarEntry> entries = jar.entries();
        while (entries.hasMoreElements()) {
            JarEntry entry = entries.nextElement();
            String name = ZipSecurity.canonicalEntryName(entry.getName());
            // A merged fat jar repeats folder entries, which carry no content.
            ZipSecurity.firstSighting(names, name, entry.isDirectory(),
                    () -> "Mod archive contains a duplicate normalized entry: " + name);
        }
    }

    private static JsonObject parseJsonObject(String content, String name) throws IOException {
        validateJsonDepth(content, name);
        try {
            JsonObject parsed = GSON.fromJson(content, JsonObject.class);
            if (parsed == null) throw new IOException(name + " root is missing");
            return parsed;
        } catch (JsonParseException | IllegalStateException e) {
            throw new IOException("Could not parse " + name + ": " + e.getMessage(), e);
        }
    }

    private static void validateJsonDepth(String content, String name) throws IOException {
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int index = 0; index < content.length(); index++) {
            char value = content.charAt(index);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (value == '\\') {
                    escaped = true;
                } else if (value == '"') {
                    inString = false;
                }
                continue;
            }
            if (value == '"') {
                inString = true;
            } else if (value == '{' || value == '[') {
                if (++depth > MAX_JSON_DEPTH) {
                    throw new IOException(name + " nesting exceeds "
                            + MAX_JSON_DEPTH + " levels");
                }
            } else if ((value == '}' || value == ']') && depth > 0) {
                depth--;
            }
        }
    }

    /** The toml's minecraft version, or the release before the host when a range holding the host hides an older build. */
    private String builtVersionFromToml(JarFile jar, String tomlContent) {
        String older = olderBuildInsideRange(Path.of(jar.getName()), minecraftVersionRange(tomlContent),
                RetromodVersion.TARGET_MC_VERSION);
        return older != null ? older : extractMcVersionFromToml(tomlContent);
    }

    /** Reads the minecraft versionRange out of the dependency entry whose modId is "minecraft", in either TOML form. */
    private String extractMcVersionFromToml(String tomlContent) {
        String range = minecraftVersionRange(tomlContent);
        return range == null ? null : parseMavenVersionRange(range);
    }

    /** The versionRange text of the minecraft dependency block or inline entry, or null. */
    static String minecraftVersionRange(String tomlContent) {
        // Inline entries first: the block split below reads a file's whole preamble as one block, so a double-quoted
        // array listing neoforge before minecraft would give the neoforge range.
        String inline = inlineDependencyRange(tomlContent, "minecraft");
        if (inline != null) return inline;
        String[] blocks = DEPENDENCY_BLOCK_SPLIT.split(tomlContent);

        for (String block : blocks) {
            if (block.contains("modId") && block.contains("minecraft")) {
                java.util.regex.Matcher idMatcher = java.util.regex.Pattern
                    .compile("modId\\s*=\\s*\"minecraft\"")
                    .matcher(block);

                if (idMatcher.find()) {
                    java.util.regex.Matcher rangeMatcher = java.util.regex.Pattern
                        .compile("versionRange\\s*=\\s*\"([^\"]+)\"")
                        .matcher(block);

                    if (rangeMatcher.find()) {
                        return rangeMatcher.group(1);
                    }
                }
            }
        }

        return null;
    }

    /** The versionRange of the first inline dependency entry naming {@code modId}, such as Zoomify's dependencies.zoomify = [...]. */
    private static String inlineDependencyRange(String tomlContent, String modId) {
        for (ModsTomlEntries.Entry entry : ModsTomlEntries.inlineDependencies(tomlContent)) {
            String range = entry.get("versionRange");
            if (modId.equals(entry.get("modId")) && range != null && !range.isEmpty()) return range;
        }
        return null;
    }

    /** The release before {@code host} when a finite Forge or NeoForge range holds the host and the jar uses that release. */
    static String olderBuildInsideRange(Path jar, String range, String host) {
        // Such a range otherwise reads as the host's own (#174), so a 26.3 build declaring [26.3,26.4] got no repairs.
        String lower = range == null ? null : finiteRangeHoldingHost(range, host);
        if (lower == null || RetromodVersion.compareMcVersions(lower, host) >= 0) return null;
        return previousReleaseBuild(jar, lower, host);
    }

    /** The release before the host, or {@code declared} when newer on that release's line; null without evidence. */
    private static String previousReleaseBuild(Path jar, String declared, String host) {
        if (ReleaseBuildEvidence.judge(jar, host) != ReleaseBuildEvidence.Verdict.PREVIOUS) return null;
        String previous = ReleaseBuildEvidence.previousRelease(host);
        boolean newerOnPreviousLine = declared != null && RetromodVersion.sameMinorVersion(declared, previous)
                && RetromodVersion.compareMcVersions(declared, previous) > 0;
        LOGGER.debug(RetromodLog.DETAIL, "{} names what Minecraft {} had and {} does not, so it is read as built for {}",
                fileName(jar.toString()), previous, host, newerOnPreviousLine ? declared : previous);
        return newerOnPreviousLine ? declared : previous;
    }

    /** The build hidden by a Fabric or Quilt constraint from the previous release's line past the host, else {@code declared}. */
    private static String fabricBuildInsideRange(Path jar, List<String> constraints, String declared) {
        String host = RetromodVersion.TARGET_MC_VERSION;
        String previous = host == null ? null : ReleaseBuildEvidence.previousRelease(host);
        // Only a reading on the previous release's line moves. An older one, such as >=26.2 <27, was always translated
        // from its lower bound, and the names table cannot tell its build from the previous release's: 26.4 brought
        // back VertexFormat and RenderPipeline from 26.2, and 26.2's own names are not in it.
        if (previous == null || declared == null || !RetromodVersion.sameMinorVersion(declared, previous)
                || !FabricVersionPredicate.admitsFromLine(constraints, host, previous)) {
            return declared;
        }
        if (ReleaseBuildEvidence.judge(jar, host) == ReleaseBuildEvidence.Verdict.HOST) return host;
        String older = previousReleaseBuild(jar, declared, host);
        return older != null ? older : declared;
    }

    /**
     * Reads a value from the first [[mods]] block, or the first entry of an inline mods array. The
     * simple TOML reader deliberately cannot model arrays of tables, so allowing later dependency
     * blocks to overwrite modId made old Forge mods appear to be their final dependency instead of
     * the mod itself.
     */
    private String extractPrimaryModValue(String tomlContent, String key, String fallback) {
        String block = firstModsBlock(tomlContent);
        if (block == null) {
            // The inline form writes the mods as mods = [{modId = 'zoomify', ...}].
            List<ModsTomlEntries.Entry> inline = ModsTomlEntries.inlineMods(tomlContent);
            String value = inline.isEmpty() ? null : inline.get(0).get(key);
            return value == null || value.isBlank() ? fallback : value.trim();
        }
        java.util.regex.Matcher valueMatcher = java.util.regex.Pattern
                .compile("(?m)^\\s*" + java.util.regex.Pattern.quote(key)
                        + "\\s*=\\s*[\"']([^\"']+)[\"']")
                .matcher(block);
        return valueMatcher.find() ? valueMatcher.group(1).trim() : fallback;
    }

    /**
     * The text of the first {@code [[mods]]} table, or null when there is none.
     *
     * <p>Split on the table headers rather than scanning for one with a multiline regex. The regex
     * form retried at every line start and let its leading {@code \s*} consume the rest of the file
     * each time, so a metadata file that is mostly blank lines cost time quadratic in its length.
     * The file comes out of a mod jar, so that was a scan of the mods folder turning into minutes of
     * CPU on one crafted jar, before any decision about transforming it.
     */
    private static String firstModsBlock(String tomlContent) {
        for (String chunk : TABLE_HEADER_SPLIT.split(tomlContent)) {
            if (MODS_HEADER.matcher(chunk).lookingAt()) return chunk;
        }
        return null;
    }

    /**
     * Derive the Minecraft version from a NeoForge mod's declared loader range.
     *
     * <p>Plenty of NeoForge mods declare no {@code minecraft} dependency at all, because the
     * {@code neoforge} range already pins the version. Retromod read only the {@code minecraft}
     * block, so those mods came back with no version, and a mod with no version is skipped rather
     * than transformed. The mod then reached the game untouched and failed on the first class
     * Minecraft had moved, with nothing in the log to say Retromod had passed it over (#251).
     *
     * <p>NeoForge's own numbering carries the answer and needs no table. On the 1.x line a build is
     * {@code <mcMinor>.<mcPatch>.<build>}, so {@code 21.1.79} is Minecraft 1.21.1. From 26 onward
     * the Minecraft version is the first three components, so {@code 26.1.2.101} is 26.1.2.
     *
     * <p>Only a lower bound whose leading component falls in NeoForge's own range is accepted.
     * NeoForge's 1.20.1 builds ship under the Forge coordinates and are numbered {@code 47.x}, so
     * that range says nothing about the Minecraft version. It is declined rather than read as
     * either 1.47 or 47.1, both of which would feed the shim chain a version that never existed.
     *
     * @return the Minecraft version, or null when the range does not determine one
     */
    private String inferMcVersionFromNeoForgeRange(String tomlContent) {
        String range = extractLoaderVersionRange(tomlContent, "neoforge");
        if (range == null) return null;
        String lowerBound = parseMavenVersionRange(range);
        if (lowerBound == null) return null;
        lowerBound = withoutPreReleaseOnUnprefixedHost(lowerBound);

        String[] parts = lowerBound.split("\\.");
        if (parts.length < 2) return null;

        // Every component is reparsed and the result rebuilt from the parsed numbers. The range
        // comes out of a mod's own metadata, so anything echoed through verbatim is attacker text:
        // a bound like "26.2.x/../.." would otherwise yield a version string carrying a path
        // separator, and "21." followed by four thousand digits would yield a four thousand
        // character version. Rebuilding guarantees the result is digits and dots.
        int[] number = new int[Math.min(parts.length, 3)];
        for (int i = 0; i < number.length; i++) {
            number[i] = parseVersionComponent(parts[i]);
            if (number[i] < 0) return null;
        }

        int leading = number[0];
        if (leading >= FIRST_NEOFORGE_MAJOR && leading < FIRST_UNPREFIXED_MC_MAJOR) {
            return "1." + number[0] + "." + number[1];
        }
        if (leading >= FIRST_UNPREFIXED_MC_MAJOR && leading < FORGE_NUMBERING_FLOOR) {
            // Each year's Minecraft versions start at .1, so a 26.0 floor names the whole NeoForge 26 line and no
            // release. ModernFix for 26.3 declares only [26.0,), which read as 26.0, a version no shim path starts at.
            if (number[1] == 0) return null;
            return number.length >= 3
                    ? number[0] + "." + number[1] + "." + number[2]
                    : number[0] + "." + number[1];
        }
        return null;
    }

    /** A NeoForge bound without its qualifier where that is safe: a 26.x one always, a 1.x-line one on a 26.x host. */
    private static String withoutPreReleaseOnUnprefixedHost(String bound) {
        int qualifier = qualifierStart(bound);
        if (qualifier <= 0) return bound;
        String digits = bound.substring(0, qualifier);
        int major = parseVersionComponent(digits.split("\\.", 2)[0]);
        // 26.x builds are betas too, and Jade for 26.3 declares only [26.3-beta, ). Their leading
        // numbers are the Minecraft version, so the qualifier cannot mislead; kept, it left the
        // bound unreadable and the mod's own version was taken for the Minecraft one.
        if (major >= FIRST_UNPREFIXED_MC_MAJOR && major < FORGE_NUMBERING_FLOOR) return digits;
        if (!hostIsUnprefixed()) return bound;
        // NeoForge's 20.x and 21.0 builds were betas, so a 1.21 library such as Cloth Config
        // declares only [21.0.110-beta,). No jar from that line runs as it is on 26.x. On a 1.x
        // host the bound can belong to a jar that runs there: EMI for 1.21.1 declares only
        // [20.4.72-beta,), which would read as 1.20.4, the trap TerraBlender's [20.4,) was.
        return major >= FIRST_NEOFORGE_MAJOR && major < FIRST_UNPREFIXED_MC_MAJOR ? digits : bound;
    }

    /** Where a pre-release or build qualifier such as -beta starts, or -1. */
    private static int qualifierStart(String bound) {
        for (int i = 0; i < bound.length(); i++) {
            if (bound.charAt(i) == '-' || bound.charAt(i) == '+') return i;
        }
        return -1;
    }

    /** Whether the host is 26 or newer, the line where Minecraft dropped its 1. prefix. */
    private static boolean hostIsUnprefixed() {
        String host = RetromodVersion.TARGET_MC_VERSION;
        try {
            return host != null && RetromodVersion.compareMcVersions(host,
                    String.valueOf(FIRST_UNPREFIXED_MC_MAJOR)) >= 0;
        } catch (NumberFormatException unreadable) {
            // A host version too odd to compare keeps every bound as it is.
            return false;
        }
    }

    /**
     * Whether a version bound out of mod metadata is shaped like a version at all.
     *
     * <p>Permissive about the punctuation real mods use, and strict about length and character
     * class. A bound is not a free text field, and treating it as one let a crafted range become a
     * version string of arbitrary length.
     */
    private static boolean isVersionLike(String bound) {
        if (bound == null || bound.isEmpty() || bound.length() > MAX_VERSION_LENGTH) return false;
        boolean digit = false;
        for (int i = 0; i < bound.length(); i++) {
            char c = bound.charAt(i);
            if (c >= '0' && c <= '9') { digit = true; continue; }
            boolean allowed = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || c == '.' || c == '-' || c == '_' || c == '+';
            if (!allowed) return false;
        }
        return digit;
    }

    /**
     * A single version component as a non-negative number, or -1 when it is anything else.
     *
     * <p>Deliberately stricter than {@link Integer#parseInt}, which accepts a leading sign and
     * non-ASCII digits. A version component is ASCII digits and nothing else.
     */
    private static int parseVersionComponent(String part) {
        if (part.isEmpty() || part.length() > MAX_VERSION_COMPONENT_DIGITS) return -1;
        for (int i = 0; i < part.length(); i++) {
            if (part.charAt(i) < '0' || part.charAt(i) > '9') return -1;
        }
        try {
            return Integer.parseInt(part);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** The {@code versionRange} of one loader dependency block or inline entry, or null when it declares none. */
    private String extractLoaderVersionRange(String tomlContent, String loaderModId) {
        // Inline entries first, for the same reason as in minecraftVersionRange.
        String inline = inlineDependencyRange(tomlContent, loaderModId);
        if (inline != null) return inline;
        for (String block : DEPENDENCY_BLOCK_SPLIT.split(tomlContent)) {
            if (!java.util.regex.Pattern.compile("modId\\s*=\\s*\"" + loaderModId + "\"")
                    .matcher(block).find()) {
                continue;
            }
            java.util.regex.Matcher range = java.util.regex.Pattern
                    .compile("versionRange\\s*=\\s*\"([^\"]+)\"").matcher(block);
            if (range.find()) return range.group(1);
        }
        return null;
    }

    /**
     * Old Forge metadata sometimes omits the minecraft dependency entirely. Accept the common
     * version shape where the mod version starts with a supported Minecraft version followed by
     * a separator, for example 1.16.4-0.3.9. Plain mod semver such as 1.3.0 is not inferred.
     */
    private String inferMcVersionFromModVersion(String modVersion) {
        String inferred = leadingMcVersion(modVersion);
        if (inferred != null) {
            LOGGER.debug(RetromodLog.DETAIL, "Inferred Minecraft {} from mod version {} because its metadata has no "
                    + "minecraft dependency", inferred, modVersion);
        }
        return inferred;
    }

    /**
     * Forge MDK builds stamp {@code Implementation-Version} with the Gradle project version, and
     * many mods name that {@code <minecraft>-<mod>} while their toml version leaves the Minecraft
     * version out or is {@code ${file.jarVersion}}. It is read through the same pattern as the
     * toml version, so a plain {@code 1.0.0} still names no Minecraft version. The loader range
     * comes only after the file name, as the last fallback: a 1.18.2 mod can still declare the
     * {@code [36,)} floor it was generated with on 1.16.5.
     *
     * <p>The manifest is read with the same size bound as the toml. An unreadable or oversized
     * manifest names no version instead of failing detection, because the jar was detectable
     * before this fallback existed.
     */
    private String inferMcVersionFromManifest(JarFile jar) {
        return inferMcVersionFromManifest(jar, true);
    }

    /** The NeoForge range's Minecraft version when it is a 26.x one, else null. */
    private String unprefixedNeoForgeRange(String tomlContent) {
        String version = inferMcVersionFromNeoForgeRange(tomlContent);
        if (version == null) return null;
        return RetromodVersion.compareMcVersions(version, String.valueOf(FIRST_UNPREFIXED_MC_MAJOR)) >= 0 ? version : null;
    }

    /** The manifest's Build-On-Minecraft, or with {@code guess} a version leading its Implementation-Version. */
    private String inferMcVersionFromManifest(JarFile jar, boolean guess) {
        JarEntry manifestEntry = jar.getJarEntry(JarFile.MANIFEST_NAME);
        if (manifestEntry == null) {
            return null;
        }
        String implementationVersion;
        String builtOn;
        try (InputStream input = jar.getInputStream(manifestEntry)) {
            Manifest manifest = new Manifest(new ByteArrayInputStream(
                    ZipSecurity.safeReadAllBytes(input, MAX_METADATA_SIZE)));
            implementationVersion = manifest.getMainAttributes()
                    .getValue(Attributes.Name.IMPLEMENTATION_VERSION);
            builtOn = manifest.getMainAttributes().getValue("Build-On-Minecraft");
        } catch (IOException | RuntimeException unreadable) {
            return null;
        }
        // Some builds name the version outright. TerraBlender 1.21.1 does, and declares only an
        // open neoforge [20.4,) range, which otherwise read as a 1.20.4 mod to translate.
        if (builtOn != null && EXACT_MC_VERSION.matcher(builtOn.trim()).matches()) {
            LOGGER.debug(RetromodLog.DETAIL, "Read Minecraft {} from the jar manifest's Build-On-Minecraft because its "
                    + "metadata has no minecraft dependency", builtOn.trim());
            return builtOn.trim();
        }
        String inferred = guess ? leadingMcVersion(implementationVersion) : null;
        if (inferred != null) {
            LOGGER.debug(RetromodLog.DETAIL, "Inferred Minecraft {} from the jar manifest's Implementation-Version "
                    + "because its metadata has no minecraft dependency", inferred);
        }
        return inferred;
    }

    /** Each Forge major and the one Minecraft version it was released for, from Forge's maven-metadata.xml. */
    private static final Map<Integer, String> FORGE_MAJOR_MC = Map.ofEntries(
            Map.entry(25, "1.13.2"), Map.entry(26, "1.14.2"), Map.entry(27, "1.14.3"),
            Map.entry(28, "1.14.4"), Map.entry(29, "1.15"), Map.entry(30, "1.15.1"),
            Map.entry(31, "1.15.2"), Map.entry(32, "1.16.1"), Map.entry(33, "1.16.2"),
            Map.entry(34, "1.16.3"), Map.entry(35, "1.16.4"), Map.entry(36, "1.16.5"),
            Map.entry(37, "1.17.1"), Map.entry(38, "1.18"), Map.entry(39, "1.18.1"),
            Map.entry(40, "1.18.2"), Map.entry(41, "1.19"), Map.entry(42, "1.19.1"),
            Map.entry(43, "1.19.2"), Map.entry(44, "1.19.3"), Map.entry(45, "1.19.4"),
            Map.entry(46, "1.20"), Map.entry(47, "1.20.1"), Map.entry(48, "1.20.2"),
            Map.entry(49, "1.20.3"), Map.entry(50, "1.20.6"), Map.entry(51, "1.21"),
            Map.entry(52, "1.21.1"), Map.entry(53, "1.21.3"), Map.entry(54, "1.21.4"),
            Map.entry(55, "1.21.5"), Map.entry(56, "1.21.6"), Map.entry(57, "1.21.7"),
            Map.entry(58, "1.21.8"), Map.entry(59, "1.21.9"), Map.entry(60, "1.21.10"),
            Map.entry(61, "1.21.11"), Map.entry(62, "26.1"), Map.entry(63, "26.1.1"),
            Map.entry(64, "26.1.2"), Map.entry(65, "26.2"), Map.entry(66, "26.3"),
            Map.entry(67, "26.4"), Map.entry(68, "26.4.1"));

    private static final java.util.regex.Pattern JAVAFML_LOADER_FLOOR = java.util.regex.Pattern.compile(
            "(?m)^\\s*loaderVersion\\s*=\\s*[\"']\\s*[\\[(]\\s*(\\d{1,3})");
    private static final java.util.regex.Pattern FORGE_LANGUAGE = java.util.regex.Pattern.compile(
            "(?m)^\\s*modLoader\\s*=\\s*[\"'](?:javafml|lowcodefml)[\"']");
    private static final java.util.regex.Pattern LEADING_MAJOR = java.util.regex.Pattern.compile(
            "^\\s*[\\[(]?\\s*(\\d{1,3})");

    // A toml means Minecraft 1.13 or newer, and the lookarounds keep the token whole, so mod
    // versions such as 1.1.24 or 2.5.1 and suffixes such as forge+ never count.
    private static final java.util.regex.Pattern NAMED_MC_VERSION = java.util.regex.Pattern.compile(
            "(?<![0-9.])(1\\.(?:1[3-9]|2[01])(?:\\.\\d{1,2})?|2[6-9]\\.\\d{1,2}(?:\\.\\d{1,2})?)(?![0-9]|\\.[0-9])");

    /**
     * The last fallbacks for a Forge toml with no minecraft dependency: the version its file name
     * names, else the floor its Forge requirements set. A floor can lag, since a mod may keep the
     * one its template had, but an unknown version leaves the mod untranslated on every path, and
     * on a host with new member names that always fails. An older floor costs only older shims,
     * which find nothing of theirs in newer code, the same as an open minecraft range.
     */
    private String inferMcVersionFromNameOrForgeFloor(String jarPath, String tomlContent) {
        String floor = forgeFloorMcVersion(tomlContent);
        String named = inferMcVersionFromFileName(jarPath, floor);
        if (named != null) return named;
        if (floor != null) {
            LOGGER.debug(RetromodLog.DETAIL, "Read Minecraft {} as the floor of the Forge version {} requires, because "
                    + "its metadata has no minecraft dependency", floor, fileName(jarPath));
        }
        return floor;
    }

    /** The Minecraft version of the highest Forge major the toml requires, or null. */
    private String forgeFloorMcVersion(String tomlContent) {
        int major = -1;
        // javafml's loaderVersion is the Forge major on Forge and NeoForge 1.20.1 alike.
        if (FORGE_LANGUAGE.matcher(tomlContent).find()) {
            java.util.regex.Matcher loader = JAVAFML_LOADER_FLOOR.matcher(tomlContent);
            if (loader.find()) major = Integer.parseInt(loader.group(1));
        }
        String forgeRange = extractLoaderVersionRange(tomlContent, "forge");
        if (forgeRange != null) {
            java.util.regex.Matcher forge = LEADING_MAJOR.matcher(forgeRange);
            if (forge.find()) major = Math.max(major, Integer.parseInt(forge.group(1)));
        }
        return FORGE_MAJOR_MC.get(major);
    }

    /** The one Minecraft version a jar's file name names, at or above the floor when there is one. */
    private String inferMcVersionFromFileName(String jarPath, String floor) {
        String name = fileName(jarPath);
        Set<String> named = new LinkedHashSet<>();
        java.util.regex.Matcher matcher = NAMED_MC_VERSION.matcher(name);
        while (matcher.find()) named.add(matcher.group(1));
        // Two versions, as in forge+1.17-1.20.4, name the range a mod supports, not its build.
        if (named.size() != 1) return null;
        String version = named.iterator().next();
        if (floor != null && RetromodVersion.compareMcVersions(version, floor) < 0) return null;
        LOGGER.debug(RetromodLog.DETAIL, "Read Minecraft {} from the file name {} because its metadata has no "
                + "minecraft dependency", version, name);
        return version;
    }

    /**
     * The newest Minecraft version a mod jar shows it was built for, never older than {@code declared}. A declared floor
     * can lag far behind the build, such as {@code [1,)} on a 1.20.1 jar, and data read as older than it is gets fixes
     * it already had, so the version the loader requirement implies and the one version the file name names count too.
     * Null when nothing names a version.
     */
    public String buildVersion(Path jar, String declared) {
        List<String> evidence = new ArrayList<>();
        addVersion(evidence, firstVersionNumber(declared));
        String oldest = null;
        try (JarFile file = new JarFile(jar.toFile())) {
            // The same metadata file the declared version came from, since a jar built for several loaders carries
            // each one's, often for different Minecraft versions.
            String metadata = chosenMetadata(file);
            boolean neoToml = ForgeTomlChoice.NEOFORGE_TOML.equals(metadata);
            if (neoToml || ForgeTomlChoice.FORGE_TOML.equals(metadata)) {
                // Every toml mod is 1.13 or newer, NeoForge reads neoforge.mods.toml from 1.20.5, and a Forge or
                // NeoForge requirement names the builds the mod runs on.
                oldest = neoToml ? "1.20.5" : "1.13";
                String content = readMetadata(file, file.getJarEntry(metadata));
                addVersion(evidence, forgeFloorMcVersion(content));
                // A mods.toml can serve Forge and NeoForge 1.20.2 to 1.20.4 at once, and Forge ignores the neoforge lines.
                if (!"forge".equals(preferredLoader != null ? preferredLoader : defaultPreferredLoader)) {
                    addVersion(evidence, inferMcVersionFromNeoForgeRange(content));
                    addVersion(evidence, fmlFloorMcVersion(content, neoToml));
                }
            } else if (FABRIC_JSON.equals(metadata) || QUILT_JSON.equals(metadata)) {
                // Fabric's metadata starts with 1.14.
                oldest = "1.14";
            }
        } catch (IOException | RuntimeException unreadable) {
            // An unreadable jar leaves only the declared version and the file name.
        }
        addVersion(evidence, onlyNamedVersion(jar.toString()));
        if (evidence.isEmpty()) return null;
        String newest = oldest;
        for (String version : evidence) {
            if (newest == null || RetromodVersion.compareMcVersions(version, newest) > 0) newest = version;
        }
        return newest;
    }

    /** NeoForge's javafml version for each Minecraft line it started, as its own FML numbering counts. */
    private static final Map<Integer, String> NEOFORGE_FML_MC = Map.of(1, "1.20.2", 2, "1.20.3");
    private static final java.util.regex.Pattern FIRST_VERSION_NUMBER =
            java.util.regex.Pattern.compile("\\d+(?:\\.\\d+)+");

    /**
     * The Minecraft version a NeoForge toml's own FML floor implies, or null. NeoForge numbers javafml from 1 for
     * 1.20.2, below Forge's majors, so a small floor counts only beside a neoforge dependency or in neoforge.mods.toml.
     */
    private String fmlFloorMcVersion(String tomlContent, boolean neoForgeToml) {
        if (!neoForgeToml && extractLoaderVersionRange(tomlContent, "neoforge") == null) return null;
        java.util.regex.Matcher loader = JAVAFML_LOADER_FLOOR.matcher(tomlContent);
        if (!FORGE_LANGUAGE.matcher(tomlContent).find() || !loader.find()) return null;
        int major = Integer.parseInt(loader.group(1));
        if (major < 1 || FORGE_MAJOR_MC.containsKey(major)) return null;
        // From FML 3 NeoForge runs 1.20.5 and newer, where no save has the old shape left.
        return major >= 3 ? "1.20.5" : NEOFORGE_FML_MC.get(major);
    }

    /** The one Minecraft version a jar's file name names, or null when it names none or several. */
    private static String onlyNamedVersion(String jarPath) {
        Set<String> named = new LinkedHashSet<>();
        java.util.regex.Matcher matcher = NAMED_MC_VERSION.matcher(fileName(jarPath));
        while (matcher.find()) named.add(matcher.group(1));
        return named.size() == 1 ? named.iterator().next() : null;
    }

    private static String firstVersionNumber(String declared) {
        java.util.regex.Matcher version = declared == null ? null : FIRST_VERSION_NUMBER.matcher(declared);
        return version != null && version.find() ? version.group() : null;
    }

    private static void addVersion(List<String> evidence, String version) {
        if (version != null) evidence.add(version);
    }

    private static String fileName(String jarPath) {
        Path name = Path.of(jarPath).getFileName();
        return name == null ? jarPath : name.toString();
    }

    private static final java.util.regex.Pattern EXACT_MC_VERSION = java.util.regex.Pattern
            .compile("1\\.(?:1[2-9]|2[0-1])(?:\\.\\d{1,2})?|26\\.\\d{1,2}(?:\\.\\d{1,2})?");

    /** The supported Minecraft version a version string starts with, or null. */
    private static String leadingMcVersion(String version) {
        if (version == null) {
            return null;
        }
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("^(?:mc)?((?:1\\.(?:1[2-9]|2[0-1])(?:\\.\\d+)?|26\\.\\d+(?:\\.\\d+)?))(?=[+_-])",
                        java.util.regex.Pattern.CASE_INSENSITIVE)
                .matcher(version.trim());
        return matcher.find() ? matcher.group(1) : null;
    }

    /**
     * Resolve a Maven version range to the mod's effective source MC version.
     *
     * <p>Host containment wins (#174): a FINITE range containing the host, e.g.
     * {@code [1.19,1.20.1]} on a 1.20.1 host, means the mod runs natively there. Taking its
     * lower bound made Retromod transform a working multi-version mod as "a 1.19 mod" and
     * break it. Such a range now reads as host-version, so {@code needsTransformation} skips
     * the mod. Open ranges like {@code [1.19,)} keep the old lower-bound behavior: on a 26.x
     * host that 1.19 mod genuinely needs translation.
     *
     * <p>Otherwise: the lower bound: "[1.21,1.21.1)" -> "1.21", "[1.21.8,)" -> "1.21.8".
     */
    private String parseMavenVersionRange(String range) {
        String trimmed = range.trim();
        String clean = trimmed.replaceAll("[\\[\\]()\\s]", "");
        String[] parts = clean.split(",", -1);
        // The bound is a mod's own text. Everything downstream treats it as a version: it is
        // compared, logged, written into the AOT metadata, and pattern matched. An unbounded bound
        // made those consumers the slow part, so refuse anything that is not shaped like a version.
        String lower = parts.length > 0 && isVersionLike(parts[0]) ? withoutPrereleaseMarker(parts[0]) : null;

        String host = RetromodVersion.TARGET_MC_VERSION;
        if (finiteRangeHoldingHost(range, host) != null) {
            LOGGER.debug(RetromodLog.DETAIL, "Mod range {} includes host {}; treating it as "
                    + "native, no transform (#174)", range, host);
            return host;
        }
        return lower;
    }

    /** The lower bound of {@code range} when the range has both bounds and holds {@code host}, else null. */
    private static String finiteRangeHoldingHost(String range, String host) {
        String trimmed = range.trim();
        String[] parts = trimmed.replaceAll("[\\[\\]()\\s]", "").split(",", -1);
        String lower = parts.length > 0 && isVersionLike(parts[0]) ? withoutPrereleaseMarker(parts[0]) : null;
        if (host == null || lower == null || parts.length < 2 || parts[1].isEmpty()) return null;
        String upper = parts[1];
        try {
            boolean lowerOk = trimmed.startsWith("(")
                    ? RetromodVersion.compareMcVersions(lower, host) < 0
                    : RetromodVersion.compareMcVersions(lower, host) <= 0;
            boolean upperOk = trimmed.endsWith(")")
                    ? RetromodVersion.compareMcVersions(host, upper) < 0
                    : RetromodVersion.compareMcVersions(host, upper) <= 0;
            return lowerOk && upperOk ? lower : null;
        } catch (Exception e) {
            // unparseable bound: the lower-bound behavior applies
            return null;
        }
    }

    // A trailing hyphen ("[26.3-,26.4)") only admits pre-releases, as in Fabric ranges (#281). Kept, it hid the
    // version from the shim chain, so a mod built for 26.3 reached a 26.4 host with no 26.3 to 26.4 repairs.
    private static String withoutPrereleaseMarker(String bound) {
        int end = bound.length();
        while (end > 0 && bound.charAt(end - 1) == '-') end--;
        return end == 0 ? null : bound.substring(0, end);
    }

    private Map<String, String> parseSimpleToml(BufferedReader reader) throws IOException {
        Map<String, String> result = new HashMap<>();
        String line;
        String currentSection = "";
        boolean inMultiLineString = false;
        StringBuilder multiLineValue = new StringBuilder();
        String multiLineKey = "";

        while ((line = reader.readLine()) != null) {
            // triple-quoted '''...''' multi-line string
            if (inMultiLineString) {
                if (line.contains("'''")) {
                    multiLineValue.append(line, 0, line.indexOf("'''"));
                    result.put(multiLineKey, multiLineValue.toString().trim());
                    if (!currentSection.isEmpty()) {
                        result.put(currentSection + "." + multiLineKey, multiLineValue.toString().trim());
                    }
                    inMultiLineString = false;
                } else {
                    multiLineValue.append(line).append("\n");
                }
                continue;
            }

            line = line.trim();

            if (line.isEmpty() || line.startsWith("#")) continue;

            if (line.startsWith("[[") && line.endsWith("]]")) {
                currentSection = line.substring(2, line.length() - 2).trim();
                continue;
            }

            if (line.startsWith("[") && line.endsWith("]")) {
                currentSection = line.substring(1, line.length() - 1).trim();
                continue;
            }

            if (line.contains("=")) {
                String[] parts = line.split("=", 2);
                String key = parts[0].trim();
                String value = parts[1].trim();

                if (value.equals("'''") || value.startsWith("'''")) {
                    inMultiLineString = true;
                    multiLineKey = key;
                    multiLineValue = new StringBuilder();
                    String after = value.substring(3);
                    if (after.contains("'''")) {
                        result.put(key, after.substring(0, after.indexOf("'''")).trim());
                        if (!currentSection.isEmpty()) {
                            result.put(currentSection + "." + key, after.substring(0, after.indexOf("'''")).trim());
                        }
                        inMultiLineString = false;
                    } else {
                        multiLineValue.append(after).append("\n");
                    }
                    continue;
                }

                value = value
                    .replaceAll("^\"|\"$", "")
                    .replaceAll("^'|'$", "")
                    .replaceAll("^\\[|\\]$", ""); // drop version-range brackets like [1.21,)

                result.put(key, value);

                if (!currentSection.isEmpty()) {
                    result.put(currentSection + "." + key, value);
                }
            }
        }

        return result;
    }

    /** Packages that hold the mod's own classes, with common libraries filtered out. */
    private Set<String> scanModPackages(JarFile jar, String modId) {
        Set<String> packages = new HashSet<>();
        if (!scanClasses) return packages;

        Enumeration<JarEntry> entries = jar.entries();
        while (entries.hasMoreElements()) {
            JarEntry entry = entries.nextElement();
            String name;
            try {
                name = ZipSecurity.safeEntryName(entry.getName());
            } catch (IOException e) {
                continue;
            }

            if (name.endsWith(".class") && !name.startsWith("META-INF")) {
                int lastSlash = name.lastIndexOf('/');
                if (lastSlash > 0) {
                    packages.add(name.substring(0, lastSlash + 1));
                }
            }
        }

        packages.removeIf(pkg ->
            pkg.startsWith("org/apache/") ||
            pkg.startsWith("com/google/") ||
            pkg.startsWith(com.retromod.util.HostLibraryNames.SLF4J_PACKAGE + "/") ||
            pkg.startsWith("kotlin/") ||
            pkg.startsWith("org/objectweb/")
        );

        return packages;
    }

    /** Loader API package references found in the mod's class bytes (constant-pool substring scan). */
    private Set<String> scanApiDependencies(JarFile jar) {
        Set<String> apis = new HashSet<>();
        if (!scanClasses) return apis;
        long remainingBytes = MAX_CLASS_SCAN_SIZE;

        Enumeration<JarEntry> entries = jar.entries();
        while (entries.hasMoreElements()) {
            JarEntry entry = entries.nextElement();
            String name;
            try {
                name = ZipSecurity.safeEntryName(entry.getName());
            } catch (IOException e) {
                continue;
            }

            if (name.endsWith(".class")) {
                if (remainingBytes <= 0) break;
                long readLimit = Math.min(ZipSecurity.DEFAULT_MAX_ENTRY_SIZE, remainingBytes);
                try (InputStream is = jar.getInputStream(entry)) {
                    byte[] bytes = ZipSecurity.safeReadAllBytes(is, readLimit);
                    remainingBytes -= bytes.length;
                    String content = new String(bytes, StandardCharsets.ISO_8859_1);

                    if (content.contains("net/fabricmc/")) {
                        apis.add("fabric-api");
                    }
                    if (content.contains("net/minecraftforge/")) {
                        apis.add("forge");
                    }
                    if (content.contains("net/neoforged/")) {
                        apis.add("neoforge");
                    }
                } catch (Exception e) {
                    // ignore unreadable entries
                    remainingBytes -= readLimit;
                }
            }
        }

        return apis;
    }

    // TODO: check apiDeps against a removed-API registry; stubbed to false for now.
    private boolean checkForRemovedApis(Set<String> apiDeps) {
        return false;
    }
}
