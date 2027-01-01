/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import com.retromod.inplace.WorkFolder;
import com.retromod.mixin.MixinCompatibilityTransformer;
import com.retromod.util.ArchivePublication;
import com.retromod.util.JarSignatureSanitizer;
import com.retromod.util.JsonSecurity;
import com.retromod.util.RetromodLog;
import com.retromod.util.ZipSecurity;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.jar.*;
import java.util.zip.*;
import java.util.regex.*;

/** Transforms Fabric mods to work on newer Minecraft versions. */
public class FabricModTransformer {

    private static final Logger LOGGER = LoggerFactory.getLogger("Retromod-FabricTransform");

    /** Per-entry extraction cap (zip-bomb guard), shared with every other archive reader. */
    private static final long MAX_ENTRY_SIZE = ZipSecurity.DEFAULT_MAX_ENTRY_SIZE;
    /** Loader metadata cap. These files are parsed as text and should stay small. */
    private static final long MAX_METADATA_SIZE = 2L * 1024 * 1024;
    /** Total extraction cap for a nested jar (zip-bomb guard); the outer jar uses its ArchiveLimits allowance. */
    private static final long MAX_TOTAL_SIZE = ZipSecurity.DEFAULT_MAX_TOTAL_SIZE;
    /** Bound for one archive traversal. */
    private static final int MAX_ENTRY_COUNT = 100_000;
    /** Maximum number of nested archive levels processed below the outer mod. */
    private static final int MAX_JIJ_DEPTH = 4;

    /**
     * Fabric mod IDs for APIs Retromod ships compatibility shims for. A mod with a
     * restrictive range on one of these (e.g. "cloth-config2": ">=6.0.0 <7.0.0")
     * would be blocked by Fabric Loader against the installed version, so we relax
     * the constraint since the bytecode is already shimmed.
     */
    private static final Set<String> SHIMMED_API_MOD_IDS = Set.of(
        // Config libraries
        "cloth-config", "cloth-config2",
        "yacl", "yet-another-config-lib", "yet_another_config_lib",
        "forge-config-api-port", "forge_config_api_port",

        // Menu / UI libraries
        "modmenu", "mod-menu",
        "libgui", "lib-gui",
        "owo-lib", "owo_lib",

        // Recipe viewers
        "roughlyenoughitems", "rei",
        "emi",
        "jei", "just-enough-items",

        // Equipment / trinkets
        "trinkets",
        "curios", "curiosapi",

        // Component / data libraries
        "cardinal-components", "cardinal-components-api",
        "cardinal-components-base", "cardinal-components-entity",
        "cardinal-components-block", "cardinal-components-world",

        // Rendering / performance
        "sodium", "iris",
        "fabric-rendering-v1", "fabric-rendering-data-attachment-v1",

        // Animation / model libraries
        "geckolib", "geckolib3", "geckolib4",

        // Cross-platform
        "architectury", "architectury-api",

        // Guide / documentation
        "patchouli",

        // Tech mod APIs
        "ae2", "appliedenergistics2",
        "botania",
        "create",
        "mekanism",
        "thermal", "thermal_foundation", "thermal_expansion",

        // Tooltips / overlays
        "jade", "waila", "wthit",

        // Compatibility / utility
        "fabric-shield-lib", "fabricshieldlib",
        "lba", "libblockattributes",
        "mixinextras", "mixin-extras",
        "autoreglib", "auto-reg-lib"
    );

    private final String targetMcVersion;
    private final RetromodTransformer bytecodeTransformer;
    /** Libraries translated before the current jar, whose stand-in copies it may reuse. */
    private SyntheticLibraries syntheticLibraries = SyntheticLibraries.NONE;
    // The outer jar's assets and data that stay in the source jar while it is translated, or null.
    private com.retromod.resources.StreamedJarResources streamedResources;

    public FabricModTransformer(String targetMcVersion) {
        this.targetMcVersion = targetMcVersion;
        this.bytecodeTransformer = RetromodTransformer.getInstance();
    }

    /**
     * Transform a Fabric mod JAR.
     *
     * @param sourceJar the original mod JAR
     * @param outputDir where to write the transformed JAR
     * @return the transformed JAR, or null if failed/skipped
     */
    public Path transformMod(Path sourceJar, Path outputDir) throws IOException {
        return transformMod(sourceJar, outputDir, SyntheticLibraries.NONE);
    }

    /**
     * Transforms a mod that may build on {@code libraries}, the translated jars handled before it.
     * Fabric loads every mod through one class loader, but an addon still has to name its
     * library's copy of a stand-in for a call into the library to link.
     */
    public Path transformMod(Path sourceJar, Path outputDir, SyntheticLibraries libraries)
            throws IOException {
        SyntheticLibraries previous = useLibraries(libraries);
        try {
            return transformMod(sourceJar, outputDir, null, false);
        } finally {
            syntheticLibraries = previous;
        }
    }

    /**
     * Transform a Fabric-compatible mod using metadata already selected by its loader.
     *
     * <p>The supplied version remains authoritative even when it is {@code null}. This keeps a
     * Quilt input from falling back to a conflicting {@code fabric.mod.json} declaration.
     */
    Path transformModWithAuthoritativeMinecraftVersion(Path sourceJar, Path outputDir,
            String sourceMcVersion, SyntheticLibraries libraries) throws IOException {
        SyntheticLibraries previous = useLibraries(libraries);
        try {
            return transformMod(sourceJar, outputDir, sourceMcVersion, true);
        } finally {
            syntheticLibraries = previous;
        }
    }

    private SyntheticLibraries useLibraries(SyntheticLibraries libraries) {
        SyntheticLibraries previous = syntheticLibraries;
        syntheticLibraries = libraries == null ? SyntheticLibraries.NONE : libraries;
        return previous;
    }

    private Path transformMod(Path sourceJar, Path outputDir, String sourceMcVersion,
            boolean sourceVersionIsAuthoritative) throws IOException {
        String originalName = sourceJar.getFileName().toString();
        String baseName = originalName.replace(".jar", "");
        String outputName = baseName + "-retromod.jar";
        Path outputJar = outputDir.resolve(outputName);

        LOGGER.debug(RetromodLog.DETAIL, "Checking Fabric mod: {}", originalName);

        validateArchiveInput(sourceJar);

        // An author opt-out means byte-for-byte pass-through.
        if (com.retromod.util.OptOutCheck.isOptedOut(sourceJar)) {
            com.retromod.util.OptOutCheck.logSkipped(sourceJar);
            Path passthrough = outputDir.resolve(originalName);
            copyArchiveReplacingAtomically(sourceJar, passthrough);
            return passthrough;
        }

        // Fabric accepts any listed range, so the mod is native when one starts at the host.
        List<String> declaredRanges = sourceVersionIsAuthoritative
            ? (sourceMcVersion == null ? List.of() : List.of(sourceMcVersion))
            : readMinecraftRanges(sourceJar);
        if (anyRangeIsNative(declaredRanges)) {
            LOGGER.debug(RetromodLog.DETAIL, "{} already targets Minecraft {}; copying it unchanged",
                originalName, targetMcVersion);

            Path directCopy = outputDir.resolve(originalName);
            copyArchiveReplacingAtomically(sourceJar, directCopy);
            return directCopy;
        }

        boolean hasMixins = checkForMixins(sourceJar);
        if (hasMixins) {
            LOGGER.debug(RetromodLog.DETAIL, "Mixin transforms are enabled for {}", originalName);
        }

        LOGGER.debug(RetromodLog.DETAIL, "Updating Fabric mod {} as {}", originalName, outputName);

        ModEnvironmentDetector.logModEnvironment(sourceJar);

        try {
            if (com.retromod.compat.OptiFineCompat.isOptiFine(sourceJar)) {
                com.retromod.compat.OptiFineCompat.handleOptiFineDetected(
                    sourceJar,
                    com.retromod.core.EnvironmentDetector.isDedicatedServer()
                );
            }
        } catch (RuntimeException e) {
            if (e.getMessage() != null && e.getMessage().contains("cancelled")) {
                throw new IOException("User cancelled OptiFine installation");
            }
        } catch (Exception e) {
            LOGGER.debug("Could not check for OptiFine: {}", e.getMessage());
        }

        // Extract the jar, transform its bytecode, patch fabric.mod.json, and repackage it with a
        // -retromod suffix.
        Path tempDir = WorkFolder.createTempDirectory("retromod-fabric-");

        // For error reporting
        String modId = extractModId(sourceJar);
        // The bytecode pass reads the same source version as the resource pass below.
        String modMcVersion = sourceVersionIsAuthoritative
            ? sourceMcVersion
            : com.retromod.resources.SourceVersionResolver.resolve(sourceJar);
        String sourceVersion = modMcVersion;
        // The bytecode pass reads the mod's own version until the finally block clears it.
        bytecodeTransformer.setModSourceVersion(modMcVersion);
        bytecodeTransformer.setModSourceJar(sourceJar);
        com.retromod.loaderapi.LoaderApiRuntime.prepare(bytecodeTransformer,
                new com.retromod.loaderapi.LoaderApiContext("fabric", targetMcVersion,
                        com.retromod.loaderapi.LoaderApiContext.TransformPath.FABRIC_JAR,
                        modMcVersion));

        com.retromod.util.ArchiveLimits.Scope admitted = null;
        try {
            // A jar over 1 GB passes the archive check first; one over 25 GB waits for approval.
            admitted = ArchiveAdmission.admit(sourceJar);
            streamedResources = com.retromod.resources.StreamedJarResources.open(sourceJar);
            Map<String, byte[]> heldEntries = extractJar(sourceJar, tempDir);

            com.retromod.mixin.MixinRefmapRepairIndex refmapRepairs =
                    collectRefmapRepairs(tempDir);
            int classesTransformed = transformClasses(tempDir, refmapRepairs, heldEntries);
            LOGGER.debug(RetromodLog.DETAIL, "Transformed {} class files", classesTransformed);

            // Wrap entrypoints in try-catch so one mod's init failure doesn't kill the game.
            wrapEntrypoints(tempDir);

            // 26.1+ uses the official namespace; remap class_/field_/method_ in mixin
            // configs, refmaps, and access wideners.
            boolean nestedArchivesPrepared = remapIntermediaryNames(tempDir, originalName);
            // A pre-26.1 host keeps intermediary refmaps, so only the targets of repaired handlers move.
            if (!RetromodPreLaunch.isUnobfuscatedTarget(targetMcVersion)) retargetRefmaps(tempDir);

            // Old mods bundle stale Fabric API modules that clash with the installed one.
            stripBundledFabricApiJars(tempDir);

            // The mod's own fabric.mod.json declares the target version, as on the Forge and
            // NeoForge path. fabric_loader_dependencies.json has timing issues.
            updateFabricModJson(tempDir);

            // The mod's own resources and data, through the same converters every path runs.
            // The source version comes from the source jar, never the rewritten tree.
            int dataMigrated = streamedResources.isEmpty()
                    ? com.retromod.resources.ModResourceMigrations.migrateDirectory(
                            tempDir, resourceContext(sourceJar, false))
                    : com.retromod.resources.ModResourceMigrations.standard().run(
                            streamedResources.over(com.retromod.resources.DirectoryResourceTree.open(tempDir)),
                            resourceContext(sourceJar, false));
            if (dataMigrated > 0) {
                LOGGER.debug(RetromodLog.DETAIL, "Updated {} resource and data file(s)", dataMigrated);
            }

            // An old mixin hook on a method the host moved goes into a new mixin of the mod's own, before the embed reads it.
            com.retromod.mixin.MixinRelocations.applyToDirectory(tempDir, bytecodeTransformer);
            // Last, a reference the host still lacks goes to Retromod's rebuilt old-shape member, which the embed then copies in.
            OldShapeRelink.applyToDirectory(tempDir, bytecodeTransformer, "fabric", targetMcVersion);

            repackageJar(tempDir, heldEntries, outputJar, sourceJar,
                    originalName, 0, !nestedArchivesPrepared);

            LOGGER.debug(RetromodLog.DETAIL, "Created transformed mod: {}", outputJar.getFileName());

            // With the loader API runtime on, name each Fabric API reference it still cannot serve.
            if (loaderApiIdentity() != null) {
                reportMissingFabricApi(outputJar, originalName);
            }

            if (!ModHealthChecker.validateTransformation(sourceJar, outputJar)) {
                LOGGER.warn("Transformation validation failed for {}, but continuing anyway", originalName);
            }

            String modName = extractModName(sourceJar);
            ModHealthChecker.registerTransformedMod(
                modId != null ? modId : baseName,
                modName != null ? modName : originalName,
                outputJar,
                sourceJar,
                outputDir.getParent() // game dir
            );

            // Debug scan: log unresolved classes/methods/fields/mixin targets.
            if (isDebugEnabled()) {
                debugScanTransformedMod(outputJar, modName != null ? modName : originalName);
            }

            if (TransformVerifier.isEnabled()) {
                TransformVerifier.verifyAndReport(outputJar,
                        modName != null ? modName : originalName, targetMcVersion);
            }

            if (ModEnvironmentDetector.isServerOnly(sourceJar)) {
                LOGGER.debug(RetromodLog.DETAIL, "{} is server-only. Joining clients do not need Retromod for this mod.",
                    originalName);
            }

            return outputJar;

        } catch (ArchiveAdmission.HeldException held) {
            // The decision already logged what the player can do, so it is not a crash to report.
            throw held;
        } catch (Exception e) {
            LOGGER.error("Failed to transform mod: {}", originalName);

            TransformationErrorHandler.handleError(
                sourceJar, e, modId, "fabric", sourceVersion
            );

            throw new IOException("Transformation failed for " + originalName + ": " + e.getMessage(), e);

        } finally {
            bytecodeTransformer.setModSourceVersion(null);
            deleteRecursively(tempDir);
            closeStreamedResources();
            if (admitted != null) admitted.close();
        }
    }

    private void closeStreamedResources() {
        if (streamedResources == null) return;
        try {
            streamedResources.close();
        } catch (IOException e) {
            LOGGER.debug("Could not close the source jar: {}", e.getMessage());
        }
        streamedResources = null;
    }

    /** Logs the Fabric API references the host lacks, in the jar and the jars it nests; never fails the transform. */
    private void reportMissingFabricApi(Path outputJar, String originalName) {
        try {
            // The check reads the whole jar into memory, so a very large one is left out.
            if (Files.size(outputJar) > ZipSecurity.DEFAULT_MAX_ENTRY_SIZE) {
                LOGGER.debug("Skipped the Fabric API reference check of {}: the jar is over {}",
                        originalName, com.retromod.util.ArchiveCheck.humanBytes(ZipSecurity.DEFAULT_MAX_ENTRY_SIZE));
                return;
            }
            com.retromod.loaderapi.fabric.v26.FabricApiLinkCheck.reportJar(
                    Files.readAllBytes(outputJar), originalName, targetMcVersion);
        } catch (IOException | RuntimeException e) {
            LOGGER.debug("Could not check Fabric API references of {}: {}", originalName,
                    e.getMessage());
        }
    }

    /** The loader API runtime identity for jars this transformer writes, or null while it is off. */
    private String loaderApiIdentity() {
        return com.retromod.loaderapi.LoaderApiRuntime.translationIdentity("fabric", targetMcVersion);
    }

    /** The resource migration context for one jar on this host. */
    private com.retromod.resources.MigrationContext resourceContext(Path sourceJar,
            boolean nested) {
        var source = com.retromod.resources.SourceVersionResolver.inspect(sourceJar);
        // A Quilt mod keeps Quilt as its target loader, since it runs on a Quilt host, which reads
        // Fabric's resource conditions.
        return com.retromod.resources.MigrationContext.builder(targetMcVersion)
                .source(source)
                .targetLoader(source.loader() == com.retromod.resources.MigrationContext.Loader.QUILT
                        ? com.retromod.resources.MigrationContext.Loader.QUILT
                        : com.retromod.resources.MigrationContext.Loader.FABRIC)
                .equipmentAssets(com.retromod.shim.common.LegacyEquipmentBridge
                        .isRegistered(bytecodeTransformer))
                .nested(nested)
                .build();
    }

    /** Read the mod ID from fabric.mod.json. */
    private String extractModId(Path jarPath) {
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            ZipEntry entry = jar.getEntry("fabric.mod.json");
            if (entry != null) {
                String content = readUtf8Metadata(jar, entry);
                Pattern pattern = Pattern.compile("\"id\"\\s*:\\s*\"([^\"]+)\"");
                Matcher matcher = pattern.matcher(content);
                if (matcher.find()) {
                    return matcher.group(1);
                }
            }
        } catch (Exception e) {
            LOGGER.debug("Could not extract mod ID");
        }
        return null;
    }

    /** Read the Minecraft ranges fabric.mod.json depends on, or an empty list. */
    private List<String> readMinecraftRanges(Path jarPath) throws IOException {
        validateArchiveInput(jarPath);
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            ZipEntry entry = jar.getEntry("fabric.mod.json");
            if (entry == null) return List.of();
            try (InputStream input = jar.getInputStream(entry)) {
                return FabricMetadataCompat.readMinecraftRanges(
                        ZipSecurity.safeReadAllBytes(input, MAX_METADATA_SIZE));
            }
        }
    }

    /** Read the mod display name from fabric.mod.json. */
    private String extractModName(Path jarPath) {
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            ZipEntry entry = jar.getEntry("fabric.mod.json");
            if (entry != null) {
                String content = readUtf8Metadata(jar, entry);
                Pattern pattern = Pattern.compile("\"name\"\\s*:\\s*\"([^\"]+)\"");
                Matcher matcher = pattern.matcher(content);
                if (matcher.find()) {
                    return matcher.group(1);
                }
            }
        } catch (Exception e) {
            LOGGER.debug("Could not extract mod name");
        }
        return null;
    }

    private static String readUtf8Metadata(JarFile jar, ZipEntry entry) throws IOException {
        try (InputStream input = jar.getInputStream(entry)) {
            return new String(ZipSecurity.safeReadAllBytes(input, MAX_METADATA_SIZE),
                    java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    private static void validateArchiveInput(Path jarPath) throws IOException {
        if (!Files.isRegularFile(jarPath, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Mod input is not a regular file: " + jarPath);
        }
    }

    /**
     * Whether a mod already targets the native version. Strict: only an exact
     * target match, a range starting at the target (">=1.21.11"), or a matching
     * major.minor wildcard ("1.21.x") passes through untouched. When unsure we
     * transform, since transforming a native mod still works but skipping an old
     * one crashes.
     */
    boolean isNativeVersionMod(String modMcVersion) {
        if (modMcVersion == null) return false;

        // A trailing '-' (">=26.1-") is Fabric's "prereleases included" marker, not the version.
        String expression = modMcVersion.trim();
        while (expression.endsWith("-")) {
            expression = expression.substring(0, expression.length() - 1).trim();
        }

        // Exact match
        if (expression.equals(targetMcVersion)) {
            LOGGER.debug("Native: exact match {}", modMcVersion);
            return true;
        }

        // These predicates prove that the declared version starts at the target.
        // Broader lower bounds do not prove which Minecraft API built the mod.
        for (String prefix : List.of(">=", "=", "~", "^")) {
            if (expression.startsWith(prefix)
                    && expression.substring(prefix.length()).trim().equals(targetMcVersion)) {
                LOGGER.debug("Native: target predicate {}", modMcVersion);
                return true;
            }
        }

        // Wildcard matching the target's major.minor ("1.21.x" for 1.21.11).
        if (expression.endsWith(".x") || expression.endsWith(".*")) {
            String base = expression.substring(0, expression.length() - 2);
            if (targetMcVersion.startsWith(base + ".")) {
                LOGGER.debug("Native: wildcard match {}", modMcVersion);
                return true;
            }
        }

        return false;
    }

    /** Whether any declared range passes {@link #isNativeVersionMod(String)}. */
    boolean anyRangeIsNative(List<String> declaredRanges) {
        return declaredRanges.stream().anyMatch(this::isNativeVersionMod);
    }

    /** Returns >0 if v1 > v2, 0 if equal, &lt;0 if v1 &lt; v2. */
    private int compareVersions(String v1, String v2) {
        try {
            String[] parts1 = v1.split("\\.");
            String[] parts2 = v2.split("\\.");

            int maxLen = Math.max(parts1.length, parts2.length);
            for (int i = 0; i < maxLen; i++) {
                int p1 = i < parts1.length ? Integer.parseInt(parts1[i].replaceAll("[^0-9]", "")) : 0;
                int p2 = i < parts2.length ? Integer.parseInt(parts2[i].replaceAll("[^0-9]", "")) : 0;
                if (p1 != p2) return p1 - p2;
            }
            return 0;
        } catch (Exception e) {
            return 0;
        }
    }

    /** Whether a mod uses Mixins. */
    private boolean checkForMixins(Path jarPath) {
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            ZipEntry fabricJson = jar.getEntry("fabric.mod.json");
            if (fabricJson != null) {
                String content = readUtf8Metadata(jar, fabricJson);
                if (content.contains("\"mixins\"") && !content.contains("\"mixins\": []")) {
                    return true;
                }
            }

            if (jar.getEntry("mixins.json") != null) return true;
            if (jar.getEntry("modid.mixins.json") != null) return true;

            var entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                if (entry.getName().endsWith(".mixins.json")) {
                    return true;
                }
            }
        } catch (Exception e) {
            LOGGER.debug("Could not check for mixins: {}", e.getMessage());
        }
        return false;
    }

    /**
     * Extract a JAR, enforcing the per-entry and total caps against real bytes
     * written rather than the attacker-controlled {@link JarEntry#getSize()}.
     */
    Map<String, byte[]> extractJar(Path jarPath, Path outputDir) throws IOException {
        return extractJar(jarPath, outputDir, null);
    }

    /** Extracts one archive using caller-provided traversal limits when present; returns the entries kept in memory. */
    Map<String, byte[]> extractJar(Path jarPath, Path outputDir,
            RetromodTransformer.NestedArchiveBudget nestedBudget) throws IOException {
        // The outer jar follows its admission allowance; a nested jar keeps the fixed limits.
        boolean outer = nestedBudget == null;
        long maxTotal = outer ? com.retromod.util.ArchiveLimits.maxTotalBytes() : MAX_TOTAL_SIZE;
        var caseSafe = new com.retromod.util.CaseSafeExtraction(String.valueOf(jarPath.getFileName()));
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            var entries = jar.entries();
            long totalSize = 0;
            int totalEntries = 0;
            Set<String> entryNames = new HashSet<>();
            var classBytes = new com.retromod.util.ArchiveLimits.ClassBytes(String.valueOf(jarPath.getFileName()));
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                if (++totalEntries > MAX_ENTRY_COUNT) {
                    throw new IOException("ZIP contains more than " + MAX_ENTRY_COUNT
                            + " entries: " + jarPath.getFileName());
                }
                String canonicalName = ZipSecurity.canonicalEntryName(entry.getName());
                // A repeated folder entry carries no content, so it is skipped.
                if (!ZipSecurity.firstSighting(entryNames, canonicalName, entry.isDirectory(),
                        () -> "ZIP contains a duplicate normalized entry: " + entry.getName())) {
                    continue;
                }
                Path outputPath = ZipSecurity.safeResolve(outputDir, entry.getName());

                if (entry.isDirectory()) {
                    if (nestedBudget != null) {
                        nestedBudget.reserve(0, entry.getName());
                    }
                    // A folder that differs only in case from an earlier one gets its entry back from the files under it.
                    if (caseSafe.claim(canonicalName)) Files.createDirectories(outputPath);
                } else if (outer && streamedResources != null && entry.getName().equals(canonicalName)
                        && com.retromod.resources.StreamedJarResources.leftInSourceJar(canonicalName, entry.getSize())) {
                    // Left in the source jar and copied at repackaging; its declared size counts now.
                    streamedResources.add(canonicalName);
                    totalSize += entry.getSize();
                    if (totalSize > maxTotal) throw totalExceeded(jarPath, maxTotal, totalSize);
                } else {
                    // On macOS and Windows a path that differs only in case from an earlier one is the
                    // same file, so such an entry stays in memory instead (M.class beside m.class).
                    boolean onDisk = caseSafe.claim(canonicalName);
                    if (onDisk) Files.createDirectories(outputPath.getParent());
                    long writtenBytes;
                    // No file in the folder passes 128 MiB, or 32 MiB for a class, since steps read them whole.
                    long readLimit = com.retromod.util.ArchiveLimits.entryLimit(entry.getName(),
                            outer ? maxTotal - totalSize : MAX_ENTRY_SIZE);
                    if (nestedBudget != null) {
                        readLimit = nestedBudget.beginRead(readLimit, entry.getName());
                    }
                    try (InputStream is = jar.getInputStream(entry)) {
                        writtenBytes = onDisk
                                ? ZipSecurity.copyBounded(is, outputPath, readLimit, entry.getName())
                                : caseSafe.hold(canonicalName, is, readLimit);
                    }
                    if (nestedBudget != null) {
                        nestedBudget.completeRead(readLimit, writtenBytes);
                    }
                    totalSize += writtenBytes;
                    if (totalSize > maxTotal) throw totalExceeded(jarPath, maxTotal, totalSize);
                    classBytes.add(entry.getName(), writtenBytes);
                }
            }
        }
        return caseSafe.held();
    }

    /** The error for a jar that unpacks past its limit, naming the jar and the limit. */
    static IOException totalExceeded(Path jar, long limit, long sizeSoFar) {
        return new IOException(jar.getFileName() + " unpacks to more than "
                + com.retromod.util.ArchiveCheck.humanBytes(limit) + " (" + sizeSoFar
                + " bytes so far). It may be a zip bomb, or a jar that declared smaller sizes "
                + "than it holds. Retromod stopped unpacking it. Download the jar again from where "
                + "you got it, or leave it out.");
    }

    /**
     * Transform every class file in a directory, giving Mixin classes the
     * extra annotation pass.
     */
    private int transformClasses(Path dir) throws IOException {
        return transformClasses(dir, com.retromod.mixin.MixinRefmapRepairIndex.empty(), Map.of());
    }

    private int transformClasses(Path dir, com.retromod.mixin.MixinRefmapRepairIndex refmapRepairs,
            Map<String, byte[]> heldEntries) throws IOException {
        final com.retromod.mixin.MixinCompatibilityTransformer mixinTransformer;
        com.retromod.mixin.MixinCompatibilityTransformer mt = null;
        try {
            mt = new com.retromod.mixin.MixinCompatibilityTransformer(bytecodeTransformer);
        } catch (Exception e) {
            LOGGER.debug("Mixin transformer not available");
        }
        mixinTransformer = mt;

        final Set<String> mixinClasses = findMixinClasses(dir);

        // Before the snapshot, so the class pass and its hierarchy see the renamed interface.
        com.retromod.shim.fabric.Pre1_20_5ArmorMaterialBridge.renameInLegacyJar(bytecodeTransformer, dir);
        com.retromod.shim.common.LegacyEquipmentBridge.renameInLegacyJar(bytecodeTransformer, dir);

        final java.util.List<Path> classFiles;
        try (var stream = Files.walk(dir)) {
            classFiles = stream
                .filter(p -> p.toString().endsWith(".class"))
                .filter(p -> !p.toString().contains("META-INF"))
                .toList();
        }

        // Frame computation and post-remap adapters inspect other classes in this archive.
        // Snapshot every class before parallel workers start rewriting the extracted files.
        Map<String, byte[]> classSnapshot = new HashMap<>();
        for (Path classFile : classFiles) {
            String className = dir.relativize(classFile).toString()
                    .replace(".class", "")
                    .replace(File.separator, "/");
            classSnapshot.put(className, Files.readAllBytes(classFile));
        }
        // Classes kept in memory join the snapshot under their own names.
        heldEntries.forEach((entryName, bytes) -> {
            String className = com.retromod.util.CaseSafeExtraction.className(entryName);
            if (className != null) classSnapshot.put(className, bytes);
        });
        final Map<String, byte[]> originalClasses = Map.copyOf(classSnapshot);

        // Classes are independent, so they can share the transform pool.
        final java.util.concurrent.atomic.AtomicInteger counter =
                new java.util.concurrent.atomic.AtomicInteger();

        // ASM needs the mod's own class hierarchy before those classes are on the classpath, and
        // the hierarchy of the libraries it bundles.
        bytecodeTransformer.setJarClassBytesProvider(BundledJarClasses.attach(
                originalClasses::get, BundledJarClasses.fromDirectory(dir)));
        // An addon's frame join of two of its library's types reads the library translated before it, as on Forge.
        bytecodeTransformer.setLinkedLibraries(syntheticLibraries);
        // A block filled into a static field of one class can be registered by another, so the
        // jar's registry ids are indexed from all its classes before any is transformed.
        bytecodeTransformer.setJarRegistryIds(
                bytecodeTransformer.indexJarRegistryIds(originalClasses.values()));
        // A final host method the jar's own access widener opens can still be overridden.
        bytecodeTransformer.setJarOpenedFinals(com.retromod.shim.common.OpenedFinalMethods.read(dir, targetMcVersion));
        // Workers and Mixin both load ASM lazily under Knot; load it here so they cannot deadlock.
        com.retromod.core.parallel.SharedLibraryPreloader.preload(
                FabricModTransformer.class.getClassLoader());
        try {
            com.retromod.core.parallel.RetromodExecutors.parallelForEach(classFiles, classFile -> {
                try {
                    String className = dir.relativize(classFile).toString()
                        .replace(".class", "")
                        .replace(File.separator, "/");
                    if (runClassPass(className, originalClasses.get(className), mixinTransformer, mixinClasses,
                            refmapRepairs, bytes -> Files.write(classFile, bytes))) {
                        counter.incrementAndGet();
                    }
                } catch (Exception e) {
                    LOGGER.warn("Could not transform class: {} ({}: {})",
                            classFile.getFileName(), e.getClass().getSimpleName(), e.getMessage());
                }
            });
            // Classes kept in memory take the same pass, and their new bytes replace the held ones.
            for (Map.Entry<String, byte[]> held : heldEntries.entrySet()) {
                String className = com.retromod.util.CaseSafeExtraction.className(held.getKey());
                if (className == null) continue;
                try {
                    if (runClassPass(className, originalClasses.get(className), mixinTransformer, mixinClasses,
                            refmapRepairs, held::setValue)) {
                        counter.incrementAndGet();
                    }
                } catch (Exception e) {
                    LOGGER.warn("Could not transform class: {} ({}: {})",
                            held.getKey(), e.getClass().getSimpleName(), e.getMessage());
                }
            }
        } finally {
            bytecodeTransformer.clearJarClassBytesProvider();
            bytecodeTransformer.clearLinkedLibraries();
            bytecodeTransformer.clearJarRegistryIds();
            bytecodeTransformer.clearJarOpenedFinals();
        }

        return counter.get();
    }

    /** Writes a class's new bytes; a file on disk or an entry kept in memory. */
    @FunctionalInterface
    private interface ClassOutput {
        void write(byte[] bytes) throws IOException;
    }

    /** Runs the class pass on one class and hands each changed version to {@code out}; true when it changed. */
    private boolean runClassPass(String className, byte[] original,
            com.retromod.mixin.MixinCompatibilityTransformer mixinTransformer, Set<String> mixinClasses,
            com.retromod.mixin.MixinRefmapRepairIndex refmapRepairs, ClassOutput out) throws IOException {
        byte[] transformed;

        if (mixinTransformer != null && mixinClasses.contains(className)) {
            // Mixin selectors are annotation text, so remap them before
            // the normal bytecode pass.
            transformed = mixinTransformer.transformMixinClass(original);
            if (transformed != original) {
                LOGGER.debug("Transformed Mixin annotations: {}", className);
            }
            byte[] remapped = bytecodeTransformer.transformClass(
                transformed != null ? transformed : original, className);
            if (remapped != null && remapped != transformed) {
                transformed = remapped;
            }
            // The member bridges and the ValueIO adapter expect Mojang names,
            // which are only available after the main Fabric remap.
            if (transformed != null) {
                byte[] repaired = mixinTransformer.applyPostRemapRepairs(
                        transformed, refmapRepairs);
                if (repaired != null && repaired != transformed) {
                    transformed = repaired;
                }
            }
        } else {
            transformed = bytecodeTransformer.transformClass(original, className);
        }

        // GUI migration also works in Mojang names and must follow the remap.
        if (transformed != null && RetromodPreLaunch.isUnobfuscatedTarget(targetMcVersion)) {
            transformed = com.retromod.shim.common.Gui2DTransformMigration.migrate(transformed);
        }

        boolean wroteFirst = false;
        if (transformed != null && transformed != original) {
            out.write(transformed);
            wroteFirst = true;
        }

        // Inject missing abstract methods for Button subclasses, in the shape the host
        // version declares (1.21.11 or 26.x), as in the CLI path.
        byte[] current = (transformed != null && transformed != original) ? transformed : original;
        byte[] patched = com.retromod.shim.common.LegacyAbstractButtonBridge.apply(current, targetMcVersion);
        if (patched != null && patched != current) {
            out.write(patched);
            return true;
        }
        return wroteFirst;
    }

    /** Adds the no-op abstract button method required by current hosts. */
    private static final Set<String> BUTTON_SUPERCLASSES = Set.of(
        "net/minecraft/client/gui/components/Button",
        "net/minecraft/client/gui/components/AbstractButton",
        "net/minecraft/client/gui/components/AbstractWidget"
    );

    private byte[] injectMissingAbstractMethods(byte[] classBytes, String className) {
        try {
            ClassReader reader = new ClassReader(classBytes);
            String superName = reader.getSuperName();
            if (superName == null) return null;

            if (!BUTTON_SUPERCLASSES.contains(superName)) {
                return null;
            }

            ClassNode classNode = new ClassNode();
            reader.accept(classNode, 0);

            String methodName = "extractContents";
            String methodDesc = "(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V";

            boolean hasMethod = false;
            for (MethodNode method : classNode.methods) {
                if (method.name.equals(methodName)) {
                    hasMethod = true;
                    break;
                }
            }

            if (hasMethod) {
                return null;
            }

            // No-op override (super is abstract, can't delegate).
            MethodNode newMethod = new MethodNode(
                Opcodes.ACC_PUBLIC,
                methodName,
                methodDesc,
                null,
                null
            );

            newMethod.instructions = new InsnList();
            newMethod.instructions.add(new InsnNode(Opcodes.RETURN));
            newMethod.maxStack = 0;
            newMethod.maxLocals = 5;

            classNode.methods.add(newMethod);

            ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            classNode.accept(writer);
            byte[] result = writer.toByteArray();
            LOGGER.debug(RetromodLog.DETAIL, "Injected missing extractContents() into {} (extends {})", className, superName);
            return result;
        } catch (Exception e) {
            LOGGER.debug("Could not inject abstract methods into {}: {}", className, e.getMessage());
            return null;
        }
    }

    /**
     * Wrap Fabric entrypoint methods (onInitialize/Client/Server) in try-catch so
     * one mod referencing a removed class during init doesn't take down the game.
     */
    // Package-private for AutoClickyFrameMergeTest, which pins the frame merge this rebuilds.
    void wrapEntrypoints(Path dir) {
        Set<String> entrypointMethods = Set.of(
            "onInitialize", "onInitializeClient", "onInitializeServer",
            "onPreLaunch"
        );

        // Rebuilding a frame needs the mod's own class hierarchy, and those classes are not on the
        // transform classpath. Reading them from the jar being unpacked is what keeps a merge of two
        // mod-owned types from widening to Object.
        final java.util.function.Function<String, byte[]> ownClasses =
                name -> readHierarchyClassBytes(dir, name);

        try (var stream = Files.walk(dir)) {
            var classFiles = stream
                .filter(p -> p.toString().endsWith(".class"))
                .filter(p -> !p.toString().contains("META-INF"))
                .filter(p -> !p.toString().contains("com/retromod/"))
                .toList();

            for (Path classFile : classFiles) {
                try {
                    byte[] original = Files.readAllBytes(classFile);
                    ClassReader reader = new ClassReader(original);
                    ClassNode classNode = new ClassNode();
                    reader.accept(classNode, 0);

                    boolean modified = false;
                    boolean hasEntrypoint = false;
                    for (MethodNode method : classNode.methods) {
                        if (entrypointMethods.contains(method.name)
                                && method.desc.equals("()V")
                                && (method.access & Opcodes.ACC_PUBLIC) != 0
                                && (method.access & Opcodes.ACC_STATIC) == 0) {
                            if (wrapMethodInTryCatch(method, classNode.name)) {
                                modified = true;
                                hasEntrypoint = true;
                                LOGGER.debug(RetromodLog.DETAIL, "Wrapped entrypoint {}.{}() in try-catch for safety",
                                    classNode.name.replace('/', '.'), method.name);
                            } else {
                                hasEntrypoint = true;
                            }
                        }
                    }

                    // Lifecycle callbacks registered in an entrypoint (CLIENT_STARTED,
                    // END_CLIENT_TICK, ...) fire independently, so wrap them too:
                    // lambda$onInitialize* bodies and static void method-reference
                    // callbacks passed to Event.register().
                    if (hasEntrypoint) {
                        for (MethodNode method : classNode.methods) {
                            boolean isCallbackLambda = method.name.startsWith("lambda$onInitialize")
                                    && method.desc.endsWith(")V")
                                    && (method.access & Opcodes.ACC_STATIC) != 0;

                            // Allowlisted callback names only, so render/tick/mouse/key
                            // methods keep propagating errors.
                            boolean isCallbackMethod = !method.name.contains("$")
                                    && !method.name.equals("<init>")
                                    && !method.name.equals("<clinit>")
                                    && !entrypointMethods.contains(method.name)
                                    && method.desc.endsWith(")V")
                                    && isLikelyCallbackMethod(method.name);

                            if (isCallbackLambda || isCallbackMethod) {
                                if (wrapMethodInTryCatch(method, classNode.name)) {
                                    modified = true;
                                    LOGGER.debug(RetromodLog.DETAIL, "Wrapped callback {}.{}() in try-catch",
                                        classNode.name.replace('/', '.'), method.name);
                                }
                            }
                        }
                    }

                    if (modified) {
                        // COMPUTE_FRAMES, but override getCommonSuperClass: MC classes can't
                        // be loaded offline, and returning Object corrupts exception-merge
                        // frames into a VerifyError (#94).
                        ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_FRAMES) {
                            @Override
                            protected String getCommonSuperClass(String type1, String type2) {
                                try {
                                    return super.getCommonSuperClass(type1, type2);
                                } catch (Exception | LinkageError e) {
                                    // Two of the mod's own types merge here when it branches between
                                    // them. Their shared type is in the jar, so read it rather than
                                    // widening to Object, which the verifier rejects as soon as the
                                    // value is passed somewhere typed (#180: two screens handed to
                                    // Minecraft.setScreen).
                                    String shared = RetromodTransformer.commonSuperViaBytes(
                                            type1, type2, ownClasses);
                                    if (shared != null) {
                                        return shared;
                                    }
                                    return RetromodTransformer.commonSuperFallback(type1, type2);
                                }
                            }
                        };
                        classNode.accept(writer);
                        Files.write(classFile, writer.toByteArray());
                    }
                } catch (Exception e) {
                    LOGGER.debug("Could not wrap entrypoints in: {}", classFile.getFileName());
                }
            }
        } catch (IOException e) {
            LOGGER.warn("Failed to scan for entrypoints: {}", e.getMessage());
        }
    }

    static byte[] readHierarchyClassBytes(Path root, String internalName) {
        if (root == null || internalName == null || internalName.isBlank()) {
            return null;
        }
        try {
            Path normalizedRoot = root.toAbsolutePath().normalize();
            if (Files.isSymbolicLink(normalizedRoot)
                    || !Files.isDirectory(normalizedRoot, LinkOption.NOFOLLOW_LINKS)) {
                return null;
            }
            Path classFile = ZipSecurity.safeResolve(
                    normalizedRoot, internalName + ".class");
            Path component = normalizedRoot;
            for (Path name : normalizedRoot.relativize(classFile)) {
                component = component.resolve(name);
                if (Files.isSymbolicLink(component)) {
                    return null;
                }
            }
            if (!Files.isRegularFile(classFile, LinkOption.NOFOLLOW_LINKS)
                    || Files.size(classFile) > RetromodTransformer.MAX_HIERARCHY_CLASS_BYTES) {
                return null;
            }
            try (InputStream input = Files.newInputStream(
                    classFile, LinkOption.NOFOLLOW_LINKS)) {
                return ZipSecurity.safeReadAllBytes(
                        input, RetromodTransformer.MAX_HIERARCHY_CLASS_BYTES);
            }
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
    }

    /**
     * Allowlist of method names that look like Fabric lifecycle/event callbacks,
     * safe to wrap. Excludes render/tick/draw/mouse/key/init/resize, which are
     * core Screen/Widget methods that must propagate errors.
     */
    private static boolean isLikelyCallbackMethod(String name) {
        return name.startsWith("on")           // onKeyPressed, onEntityJoin, onClientStarted...
            || name.equals("loadComplete")
            || name.equals("registerClientCommand")
            || name.equals("registerServerCommand")
            || name.equals("playerJoin")
            || name.equals("playerLeave")
            || name.equals("reload");
    }

    /**
     * Wrap a method body in try { ... } catch (Throwable). Returns true if modified.
     */
    private boolean wrapMethodInTryCatch(MethodNode method, String className) {
        if (method.instructions == null || method.instructions.size() == 0) {
            return false;
        }

        // Don't double-wrap.
        if (method.tryCatchBlocks != null) {
            for (TryCatchBlockNode tcb : method.tryCatchBlocks) {
                if ("java/lang/Throwable".equals(tcb.type)) {
                    return false;
                }
            }
        }

        InsnList newInsns = new InsnList();
        LabelNode tryStart = new LabelNode();
        LabelNode tryEnd = new LabelNode();
        LabelNode catchHandler = new LabelNode();
        LabelNode methodEnd = new LabelNode();

        newInsns.add(tryStart);

        // Move the original body inside the try region.
        InsnList originalInsns = method.instructions;
        while (originalInsns.size() > 0) {
            AbstractInsnNode insn = originalInsns.getFirst();
            originalInsns.remove(insn);
            newInsns.add(insn);
        }

        newInsns.add(tryEnd);
        newInsns.add(new JumpInsnNode(Opcodes.GOTO, methodEnd));

        // catch (Throwable t) { RetromodErrorHandler.handleNonFatal(className, t); }
        // handleNonFatal dedups so each unique error logs once.
        newInsns.add(catchHandler);
        newInsns.add(new VarInsnNode(Opcodes.ASTORE, method.maxLocals));
        newInsns.add(new LdcInsnNode(className.replace('/', '.')));
        newInsns.add(new VarInsnNode(Opcodes.ALOAD, method.maxLocals));
        newInsns.add(new MethodInsnNode(Opcodes.INVOKESTATIC,
            "com/retromod/core/RetromodErrorHandler", "handleNonFatal",
            "(Ljava/lang/String;Ljava/lang/Throwable;)V", false));
        newInsns.add(new InsnNode(Opcodes.RETURN));

        newInsns.add(methodEnd);
        newInsns.add(new InsnNode(Opcodes.RETURN));

        method.instructions = newInsns;

        if (method.tryCatchBlocks == null) {
            method.tryCatchBlocks = new ArrayList<>();
        }
        method.tryCatchBlocks.add(new TryCatchBlockNode(
            tryStart, tryEnd, catchHandler, "java/lang/Throwable"));

        method.maxLocals++; // extra slot for the caught exception
        method.maxStack = Math.max(method.maxStack, 4);

        return true;
    }

    /**
     * Delete bundled Fabric API modules from META-INF/jars/: they clash with the
     * installed Fabric API and carry old field/method names gone in 26.1. The "jars"
     * array entry is removed in updateFabricModJson.
     */
    private void stripBundledFabricApiJars(Path dir) {
        Path jarsDir = dir.resolve("META-INF/jars");
        if (!Files.isDirectory(jarsDir)) return;

        try (var stream = Files.list(jarsDir)) {
            List<Path> toDelete = stream
                .filter(p -> p.getFileName().toString().startsWith("fabric-"))
                .filter(p -> !NestedArchivePolicy.shouldPreserve(p))
                .toList();
            for (Path jar : toDelete) {
                LOGGER.debug(RetromodLog.DETAIL, "Stripping bundled Fabric API module: {}", jar.getFileName());
                Files.delete(jar);
            }
        } catch (Exception e) {
            LOGGER.debug("Could not strip bundled Fabric API JARs: {}", e.getMessage());
        }
    }

    /**
     * Remap intermediary names (class_/field_/method_) to Mojang official names in
     * access wideners, mixin configs, refmaps, and nested JARs.
     */
    private boolean remapIntermediaryNames(Path dir, String outerArchiveKey) throws IOException {
        // 26.1+ only. A pre-26.1 Fabric runtime still uses intermediary names, so the
        // mod's metadata already matches it and remapping would make every mixin target
        // miss (#29). Same gate as the bytecode remap in RetromodPreLaunch.
        if (!RetromodPreLaunch.isUnobfuscatedTarget(targetMcVersion)) {
            LOGGER.debug(RetromodLog.DETAIL, "Host MC {} is pre-26.1 - skipping intermediary→Mojang metadata "
                + "remap (mods keep their working intermediary names)", targetMcVersion);
            return false;
        }

        com.retromod.mapping.IntermediaryToMojangMapper mapper =
            com.retromod.mapping.IntermediaryToMojangMapper.getInstance();

        if (!mapper.isLoaded()) {
            LOGGER.warn("Intermediary→Mojang mapper not loaded, skipping metadata remap");
            return false;
        }

        int remappedFiles = 0;
        RetromodTransformer.NestedArchiveBudget nestedBudget =
                RetromodTransformer.NestedArchiveBudget.defaults();
        // Fabric applies the wideners its metadata declares under any name, so those are remapped too.
        Set<String> declaredWideners = AccessWidenerRemapper.declaredWideners(dir);

        try (var stream = Files.walk(dir)) {
            for (Path file : stream.filter(Files::isRegularFile).toList()) {
                String name = file.getFileName().toString();
                String entryPath = dir.relativize(file).toString()
                    .replace(File.separator, "/");

                if (AccessWidenerRemapper.isWidener(entryPath, declaredWideners)) {
                    remapAccessWidener(file, mapper);
                    remappedFiles++;
                } else if (isMixinConfigFile(entryPath)) {
                    remapMixinConfig(file, mapper);
                    remappedFiles++;
                } else if (name.endsWith(".jar")) {
                    String nestedKey = outerArchiveKey + "!/" + entryPath;
                    if (remapNestedJar(file, mapper, 1, nestedKey, nestedBudget)) {
                        remappedFiles++;
                    }
                } else if (isRefmapResource(entryPath)) {
                    remapRefmap(file, dir, mapper);
                    remappedFiles++;
                }
            }
        }

        if (remappedFiles > 0) {
            LOGGER.debug(RetromodLog.DETAIL, "Remapped intermediary→Mojang in {} metadata files", remappedFiles);
        }
        unsealSealedSupertypes(dir);
        return true;
    }

    /**
     * Adds access widener entries for Minecraft types the host sealed after the jar was built, so
     * its classes that extend or implement them still load. Only official-namespace hosts.
     */
    private boolean unsealSealedSupertypes(Path jarRoot) {
        if (!RetromodVersion.isUnobfuscatedTarget(targetMcVersion)) return false;
        try {
            return !SealedSupertypeUnsealer.unseal(jarRoot, ClassResourceInspector::read).isEmpty();
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Could not unseal Minecraft types for {}: {}", jarRoot.getFileName(), e.getMessage());
            return false;
        }
    }

    /** Remap an access widener from the intermediary namespace to official. */
    private void remapAccessWidener(Path awFile,
                                     com.retromod.mapping.IntermediaryToMojangMapper mapper) {
        try {
            String content = Files.readString(awFile);
            String remapped = AccessWidenerRemapper.remapToOfficial(content, mapper);
            if (!remapped.equals(content)) {
                Files.writeString(awFile, remapped);
                LOGGER.debug(RetromodLog.DETAIL, "  Remapped access widener: {}", awFile.getFileName());
            }
        } catch (Exception e) {
            LOGGER.warn("Failed to remap access widener {}: {}", awFile.getFileName(), e.getMessage());
        }
    }

    /** Remap intermediary references in a mixin config and make it non-fatal. */
    private void remapMixinConfig(Path configFile,
                                   com.retromod.mapping.IntermediaryToMojangMapper mapper) {
        try {
            String content = readJsonFile(configFile, "Mixin config JSON");
            String remapped = mapper.remapString(content);
            // Non-fatal (required=false, defaultRequire=0): broken mixins log and continue.
            remapped = makeMixinConfigNonFatal(remapped);
            if (!remapped.equals(content)) {
                Files.writeString(configFile, remapped);
                LOGGER.debug("  Remapped mixin config (non-fatal): {}", configFile.getFileName());
            }
        } catch (Exception e) {
            LOGGER.warn("Failed to remap mixin config {}: {}", configFile.getFileName(), e.getMessage());
        }
    }

    /**
     * Remap a mixin refmap JSON, replacing intermediary names with official ones.
     * Refmaps look like
     * {@code {"mappings":{"MixinClass":{"field_XXXX:Ldesc;":"target"}},"data":{"intermediary":{...}}}}.
     */
    private void remapRefmap(Path refmapFile, Path classRoot,
                              com.retromod.mapping.IntermediaryToMojangMapper mapper) {
        try {
            String content = readJsonFile(refmapFile, "Mixin refmap JSON");
            MixinCompatibilityTransformer mixinTransformer =
                    new MixinCompatibilityTransformer(bytecodeTransformer);
            String remapped = MixinRefmapRemapper.remapWithRepairs(
                    content, mapper, mixinTransformer).json();
            // The classes are already repaired, so an entry can follow the handler a repair retyped.
            remapped = com.retromod.mixin.MixinRefmapTargetRepair.apply(remapped,
                    com.retromod.mixin.MixinRefmapTargetRepair.classesIn(classRoot),
                    bytecodeTransformer.getFuzzyResolver());
            if (!remapped.equals(content)) {
                Files.writeString(refmapFile, remapped);
                LOGGER.debug(RetromodLog.DETAIL, "  Remapped refmap: {}", refmapFile.getFileName());
            }
        } catch (Exception e) {
            LOGGER.warn("Failed to remap refmap {}: {}", refmapFile.getFileName(), e.getMessage());
        }
    }

    /**
     * Builds the immutable handler plan before classes are transformed. Refmap resources are
     * written later by the metadata remap, but both passes use the same exact
     * selector planner so the class and resource decisions cannot drift.
     */
    private com.retromod.mixin.MixinRefmapRepairIndex collectRefmapRepairs(Path dir) {
        com.retromod.mixin.MixinRefmapRepairIndex repairs =
                com.retromod.mixin.MixinRefmapRepairIndex.empty();
        if (!RetromodPreLaunch.isUnobfuscatedTarget(targetMcVersion)) return repairs;

        com.retromod.mapping.IntermediaryToMojangMapper mapper =
                com.retromod.mapping.IntermediaryToMojangMapper.getInstance();
        if (!mapper.isLoaded()) return repairs;

        MixinCompatibilityTransformer mixins =
                new MixinCompatibilityTransformer(bytecodeTransformer);
        try (var files = Files.walk(dir)) {
            for (Path refmap : files.filter(Files::isRegularFile)
                    .filter(path -> {
                        String entryPath = dir.relativize(path).toString()
                                .replace(File.separator, "/");
                        return isRefmapResource(entryPath);
                    }).toList()) {
                MixinRefmapRemapper.RemapResult result =
                        MixinRefmapRemapper.remapWithRepairs(
                                readJsonFile(refmap, "Mixin refmap JSON"), mapper, mixins);
                repairs = repairs.merge(result.repairs());
            }
        } catch (Exception e) {
            LOGGER.debug("Could not prepare refmap-aware Mixin repairs: {}", e.getMessage());
        }
        return repairs;
    }

    /**
     * Remap a nested JAR (Jar-in-Jar): extract, remap, strip broken mixin entries,
     * repack.
     */
    private boolean remapNestedJar(Path jarFile,
            com.retromod.mapping.IntermediaryToMojangMapper mapper,
            int depth, String syntheticKey,
            RetromodTransformer.NestedArchiveBudget nestedBudget) throws IOException {
        if (depth > MAX_JIJ_DEPTH) return false;
        // A bundled jar that lists an entry twice keeps one copy of each, so every step below can read it.
        NestedJarEntries.withSingleEntries(jarFile, syntheticKey);
        nestedBudget.reserve(0, syntheticKey);
        if (NestedArchivePolicy.shouldPreserve(jarFile, nestedBudget, syntheticKey)) {
            LOGGER.debug("Keeping bundled provider JAR unchanged: {}", jarFile.getFileName());
            return false;
        }
        // A bundled library is built for whatever its own metadata says, read before it is rewritten.
        com.retromod.resources.MigrationContext resources = resourceContext(jarFile, true);
        Path tempDir = WorkFolder.createTempDirectory("retromod-jij-");
        try {
            Map<String, byte[]> heldEntries = extractJar(jarFile, tempDir, nestedBudget);

                // Count class transforms toward the repackage decision below. A pure
                // registration/helper JIJ has no metadata to change, so its remapped
                // bytecode would otherwise be discarded, leaving intermediary
                // Registry.register calls dead on a 26.1 host (#71).
                com.retromod.mixin.MixinRefmapRepairIndex refmapRepairs =
                        collectRefmapRepairs(tempDir);
                // A bundled library is checked against the library mods its own metadata requires, not the outer mod's.
                int classesTransformed;
                try (var requirements = bytecodeTransformer.requireLibrariesOfNestedJar(jarFile)) {
                    classesTransformed = transformClasses(tempDir, refmapRepairs, heldEntries);
                }

                int remapped = classesTransformed;
                Map<String, byte[]> nestedClassLookup = null;
                Set<String> declaredWideners = AccessWidenerRemapper.declaredWideners(tempDir);

                try (var stream = Files.walk(tempDir)) {
                    for (Path file : stream.filter(Files::isRegularFile).toList()) {
                        String name = file.getFileName().toString();
                        String entryPath = tempDir.relativize(file).toString()
                            .replace(File.separator, "/");

                        if (AccessWidenerRemapper.isWidener(entryPath, declaredWideners)) {
                            remapAccessWidener(file, mapper);
                            remapped++;
                        } else if (isMixinConfigFile(entryPath)) {
                            remapMixinConfig(file, mapper);
                            // Strip broken mixin entries from nested JARs with corrupted
                            // mixin bytecode.
                            try {
                                String json = readJsonFile(file, "Mixin config JSON");
                                if (nestedClassLookup == null) {
                                    nestedClassLookup = buildClassLookup(tempDir);
                                }
                                MixinCompatibilityTransformer mixinTransformer =
                                    new MixinCompatibilityTransformer(RetromodTransformer.getInstance());
                                String transformed = mixinTransformer.transformMixinConfig(json, nestedClassLookup);
                                // Re-run on the stripped version (remapMixinConfig handled the original).
                                transformed = makeMixinConfigNonFatal(transformed);
                                Files.writeString(file, transformed, java.nio.charset.StandardCharsets.UTF_8);
                                LOGGER.debug("  Stripped broken mixins in nested JAR config: {}", entryPath);
                            } catch (Exception e) {
                                LOGGER.debug("Could not strip mixins in nested JAR config {}: {}", entryPath, e.getMessage());
                            }
                            remapped++;
                        } else if (depth < MAX_JIJ_DEPTH && isNestedJarEntry(entryPath)) {
                            String childKey = syntheticKey + "!/" + entryPath;
                            if (remapNestedJar(
                                    file, mapper, depth + 1, childKey, nestedBudget)) {
                                remapped++;
                            }
                        } else if (isRefmapResource(entryPath)) {
                            remapRefmap(file, tempDir, mapper);
                            remapped++;
                        }
                    }
                }

                // Remap the nested fabric.mod.json, tracking whether it changed so we
                // repackage even with no class transforms. A pure config lib bundled as
                // a JIJ only needs its minecraft constraint loosened; skipping that lets
                // it reject the whole parent mod.
                boolean metadataChanged = false;
                Path nestedModJson = tempDir.resolve("fabric.mod.json");
                if (Files.exists(nestedModJson)) {
                    String before = Files.readString(nestedModJson);
                    updateFabricModJson(tempDir);
                    String after = Files.readString(nestedModJson);
                    metadataChanged = !before.equals(after);
                }
                if (unsealSealedSupertypes(tempDir)) metadataChanged = true;

                // The nested jar's own resources and data; counts toward repackage.
                remapped += com.retromod.resources.ModResourceMigrations.migrateDirectory(
                        tempDir, resources);
                // As for the outer mod, an old mixin hook on a moved method goes into a new mixin of the library's own.
                remapped += com.retromod.mixin.MixinRelocations.applyToDirectory(tempDir, bytecodeTransformer);
                // As for the outer mod, a reference the host still lacks goes to a rebuilt old-shape member.
                remapped += OldShapeRelink.applyToDirectory(tempDir, bytecodeTransformer, "fabric", targetMcVersion);

                if (remapped > 0 || metadataChanged) {
                    Path tempJar = Files.createTempFile(jarFile.getParent(),
                            "." + jarFile.getFileName() + ".", ".tmp");
                    try {
                        repackageJar(tempDir, heldEntries, tempJar, jarFile,
                                syntheticKey, depth, false);
                        moveReplacing(tempJar, jarFile);
                        LOGGER.debug(RetromodLog.DETAIL, "  Updated nested JAR: {} (classes remapped: {}, metadata changed: {})",
                                jarFile.getFileName(), remapped, metadataChanged);
                        return true;
                    } finally {
                        Files.deleteIfExists(tempJar);
                    }
                }

        } catch (IOException failure) {
            throw failure;
        } catch (Exception failure) {
            throw new IOException("Could not remap nested JAR " + jarFile.getFileName(), failure);
        } finally {
            deleteRecursively(tempDir);
        }
        return false;
    }

    private static boolean isNestedJarEntry(String entryPath) {
        if (entryPath == null || !entryPath.endsWith(".jar")) return false;
        return entryPath.startsWith("META-INF/jars/")
                || entryPath.startsWith("META-INF/jarjar/");
    }

    private static boolean isRefmapResource(String entryPath) {
        if (entryPath == null) return false;
        String name = entryPath.substring(entryPath.lastIndexOf('/') + 1)
                .toLowerCase(java.util.Locale.ROOT);
        return name.endsWith(".json") && name.contains("refmap");
    }

    /** Points the refmap entries in {@code dir} at the host methods its repaired handlers fit; returns how many files changed. */
    private int retargetRefmaps(Path dir) {
        int changed = 0;
        try (var files = Files.walk(dir)) {
            for (Path refmap : files.filter(Files::isRegularFile)
                    .filter(path -> isRefmapResource(dir.relativize(path).toString().replace(File.separator, "/")))
                    .toList()) {
                String content = readJsonFile(refmap, "Mixin refmap JSON");
                String retargeted = com.retromod.mixin.MixinRefmapTargetRepair.apply(content,
                        com.retromod.mixin.MixinRefmapTargetRepair.classesIn(dir), bytecodeTransformer.getFuzzyResolver());
                if (!retargeted.equals(content)) {
                    Files.writeString(refmap, retargeted);
                    changed++;
                }
            }
        } catch (Exception e) {
            LOGGER.debug("Could not retarget the refmaps of {}: {}", dir.getFileName(), e.toString());
        }
        return changed;
    }

    private static final Pattern MIXIN_PKG_PATTERN = Pattern.compile("\"package\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern MIXIN_ARRAY_PATTERN = Pattern.compile("\"mixins\"\\s*:\\s*\\[([^\\]]+)\\]");
    private static final Pattern QUOTED_STRING_PATTERN = Pattern.compile("\"([^\"]+)\"");

    /** Collect every Mixin class declared in the mod's mixin config files. */
    private Set<String> findMixinClasses(Path dir) {
        Set<String> mixinClasses = new HashSet<>();

        try {
            try (var stream = Files.walk(dir)) {
                // Same naming rules the rest of the pipeline uses. A narrower check here
                // left accepted config names with no Mixin repairs at all.
                stream.filter(p -> isMixinConfigFile(
                        dir.relativize(p).toString().replace(File.separator, "/")))
                    .forEach(mixinConfig -> {
                        try {
                            String content = readJsonFile(mixinConfig, "Mixin config JSON");
                            Matcher pkgMatcher = MIXIN_PKG_PATTERN.matcher(content);
                            String pkg = pkgMatcher.find() ? pkgMatcher.group(1).replace('.', '/') + "/" : "";

                            Matcher mixinMatcher = MIXIN_ARRAY_PATTERN.matcher(content);
                            if (mixinMatcher.find()) {
                                String mixinsStr = mixinMatcher.group(1);
                                Matcher classMatcher = QUOTED_STRING_PATTERN.matcher(mixinsStr);
                                while (classMatcher.find()) {
                                    mixinClasses.add(pkg + classMatcher.group(1).replace('.', '/'));
                                }
                            }

                            for (String arrayName : new String[]{"client", "server"}) {
                                Pattern arrayPattern = Pattern.compile("\"" + arrayName + "\"\\s*:\\s*\\[([^\\]]+)\\]");
                                Matcher arrayMatcher = arrayPattern.matcher(content);
                                if (arrayMatcher.find()) {
                                    String arrayStr = arrayMatcher.group(1);
                                    Matcher classMatcher2 = QUOTED_STRING_PATTERN.matcher(arrayStr);
                                    while (classMatcher2.find()) {
                                        mixinClasses.add(pkg + classMatcher2.group(1).replace('.', '/'));
                                    }
                                }
                            }
                        } catch (Exception e) {
                            LOGGER.debug("Could not parse mixin config: {}", mixinConfig.getFileName());
                        }
                    });
            }
        } catch (Exception e) {
            LOGGER.debug("Could not scan for mixin configs");
        }

        if (!mixinClasses.isEmpty()) {
            LOGGER.debug("Found {} Mixin classes to handle specially", mixinClasses.size());
        }

        return mixinClasses;
    }

    /** Patch fabric.mod.json for the target version and strip incompatible declarations. */
    private void updateFabricModJson(Path dir) throws IOException {
        Path modJson = dir.resolve("fabric.mod.json");

        if (!Files.exists(modJson)) {
            LOGGER.warn("No fabric.mod.json found - skipping metadata update");
            return;
        }

        String content = JsonSecurity.readUtf8(modJson, MAX_METADATA_SIZE,
                JsonSecurity.DEFAULT_MAX_DEPTH, "fabric.mod.json");
        String originalMcVersion = extractVersionFromContent(content);
        // A Java pin such as "21" refuses the newer Java the target needs.
        String migrated = new String(FabricMetadataCompat.openJavaDependency(
                FabricMetadataCompat.migrateLegacyFabricApiDependency(
                        content.getBytes(java.nio.charset.StandardCharsets.UTF_8))),
                java.nio.charset.StandardCharsets.UTF_8);
        String updated = updateVersionRequirements(migrated, originalMcVersion);

        updated = stripFabricApiJarReferences(updated, dir);

        // "breaks"/"conflicts" are usually stale, but Fabric Loader enforces them as hard
        // incompatibilities before any transform runs. Without stripping, translated mods
        // reject each other on old vendor declarations.
        updated = stripBreaksAndConflicts(updated);

        // "classTweakers"/"accessWidener" name files whose namespace header (intermediary
        // vs official) can mismatch the runtime and throw ClassTweakerFormatException at
        // launch. remapAccessWidener only covers one direction, so for the rest we drop
        // the declaration: the mod loses class-opening but loads. A file whose header
        // already names the runtime namespace is kept, because a mod that subclasses or
        // calls a widened member fails with IllegalAccessError without it (#249).
        if (!declaredTweakersMatchRuntime(updated, dir)) {
            updated = stripClassTweakers(updated);
        }

        Files.writeString(modJson, updated);
        LOGGER.debug(RetromodLog.DETAIL, "Updated fabric.mod.json: {} → {}", originalMcVersion, targetMcVersion);
    }

    /**
     * Whether every access widener or class tweaker the metadata declares exists and names the
     * namespace this host runs in. False when nothing is declared, so the caller's strip stays a
     * no-op for those mods.
     */
    private boolean declaredTweakersMatchRuntime(String json, Path dir) {
        List<String> declared = declaredTweakers(json);
        if (declared.isEmpty()) return false;
        String runtimeNamespace = RetromodPreLaunch.isUnobfuscatedTarget(targetMcVersion)
                ? "official" : "intermediary";
        for (String relative : declared) {
            if (!tweakerHeaderNamespace(dir, relative).equals(runtimeNamespace)) return false;
        }
        return true;
    }

    /**
     * The namespace from a widener or tweaker header such as {@code accessWidener v2 official},
     * or an empty string when the file is missing, outside the mod, or has no such header.
     */
    static String tweakerHeaderNamespace(Path dir, String relative) {
        Path root = dir.toAbsolutePath().normalize();
        Path file = root.resolve(relative).normalize();
        if (!file.startsWith(root) || !Files.isRegularFile(file)) return "";
        try {
            return tweakerHeaderNamespace(Files.readString(file, java.nio.charset.StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException e) {
            return "";
        }
    }

    /** The namespace a widener or tweaker header names, or an empty string when the text has no such header. */
    public static String tweakerHeaderNamespace(String content) {
        for (String line : content.split("\n")) {
            String header = line.trim();
            if (header.isEmpty() || header.startsWith("#")) continue;
            String[] parts = header.split("\\s+");
            boolean knownHeader = parts.length == 3
                    && (parts[0].equals("accessWidener") || parts[0].equals("classTweaker"));
            return knownHeader ? parts[2] : "";
        }
        return "";
    }

    /** The access widener and class tweaker paths a fabric.mod.json declares, whatever their extension. */
    public static List<String> declaredTweakers(String json) {
        List<String> declared = new ArrayList<>();
        Matcher single = Pattern.compile("\"accessWidener\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
        if (single.find()) declared.add(single.group(1));
        Matcher array = Pattern.compile("(?s)\"classTweakers\"\\s*:\\s*\\[([^\\]]*)\\]").matcher(json);
        if (array.find()) {
            Matcher entry = Pattern.compile("\"([^\"]+)\"").matcher(array.group(1));
            while (entry.find()) declared.add(entry.group(1));
        }
        return declared;
    }

    /**
     * Remove {@code "classTweakers"} (array) and {@code "accessWidener"} (string) from
     * fabric.mod.json. Three regex variants (middle, first, sole key) keep the JSON
     * valid wherever the field sat.
     */
    private String stripClassTweakers(String json) {
        String result = json;

        result = result.replaceAll(
                "(?s),\\s*\"classTweakers\"\\s*:\\s*\\[[^\\]]*\\]",
                "");
        result = result.replaceAll(
                "(?s)\"classTweakers\"\\s*:\\s*\\[[^\\]]*\\]\\s*,\\s*",
                "");
        result = result.replaceAll(
                "(?s)\"classTweakers\"\\s*:\\s*\\[[^\\]]*\\]",
                "");

        result = result.replaceAll(
                "(?s),\\s*\"accessWidener\"\\s*:\\s*\"[^\"]*\"",
                "");
        result = result.replaceAll(
                "(?s)\"accessWidener\"\\s*:\\s*\"[^\"]*\"\\s*,\\s*",
                "");
        result = result.replaceAll(
                "(?s)\"accessWidener\"\\s*:\\s*\"[^\"]*\"",
                "");

        return result;
    }

    /**
     * Remove the top-level {@code "breaks"}/{@code "conflicts"} objects from
     * fabric.mod.json. The inner {@code [^{}]*} only matches flat values, so a
     * nested (environment-scoped) form is left alone rather than half-stripped.
     * Each variant absorbs the adjoining comma so the JSON stays valid without a
     * separate trailing-comma cleanup pass.
     */
    private String stripBreaksAndConflicts(String json) {
        String[] targets = {"breaks", "conflicts"};
        String result = json;
        for (String target : targets) {
            // middle or last key (leading comma)
            result = result.replaceAll(
                    "(?s),\\s*\"" + target + "\"\\s*:\\s*\\{[^{}]*\\}",
                    "");
            // first key (trailing comma)
            result = result.replaceAll(
                    "(?s)\"" + target + "\"\\s*:\\s*\\{[^{}]*\\}\\s*,\\s*",
                    "");
            // sole key
            result = result.replaceAll(
                    "(?s)\"" + target + "\"\\s*:\\s*\\{[^{}]*\\}",
                    "");
        }
        return result;
    }

    /**
     * Drop bundled Fabric API JAR references from the "jars" array (matching
     * stripBundledFabricApiJars, which deletes the files themselves).
     */
    private String stripFabricApiJarReferences(String json, Path modRoot) {
        Pattern bundledApi = Pattern.compile(
                "\\{\\s*\"file\"\\s*:\\s*\"(META-INF/jars/fabric-[^\"]+\\.jar)\""
                        + "\\s*\\}\\s*,?");
        Matcher matcher = bundledApi.matcher(json);
        StringBuffer rewritten = new StringBuffer(json.length());
        while (matcher.find()) {
            boolean preserve = false;
            try {
                Path nestedJar = ZipSecurity.safeResolve(modRoot, matcher.group(1));
                preserve = NestedArchivePolicy.shouldPreserve(nestedJar);
            } catch (IOException ignored) {
                // Unsafe or absent bundled entries use the ordinary removal path.
            }
            matcher.appendReplacement(rewritten,
                    preserve ? Matcher.quoteReplacement(matcher.group()) : "");
        }
        matcher.appendTail(rewritten);
        String result = rewritten.toString();
        result = result.replaceAll(",\\s*]", "]");
        result = result.replaceAll("\"jars\"\\s*:\\s*\\[\\s*\\]\\s*,?", "");
        return result;
    }

    /** Read the minecraft version from fabric.mod.json text. */
    private String extractVersionFromContent(String json) {
        Pattern p = Pattern.compile("\"minecraft\"\\s*:\\s*\"([^\"]+)\"");
        Matcher m = p.matcher(json);
        return m.find() ? m.group(1) : "unknown";
    }

    /**
     * Pin minecraft to the exact target version and relax loader/API constraints.
     * Third-party shimmed APIs are relaxed too: their constraints would block the
     * mod at startup even though the bytecode is already transformed for the
     * installed version.
     */
    private String updateVersionRequirements(String json, String originalVersion) {
        // minecraft can be a string or an array; handle both, pinning to the target.
        Pattern minecraftArrayPattern = Pattern.compile(
            "(\"minecraft\"\\s*:\\s*)\\[[^\\]]+\\]",
            Pattern.MULTILINE
        );
        String updated = minecraftArrayPattern.matcher(json).replaceAll(
            "$1\"" + targetMcVersion + "\""
        );

        Pattern minecraftPattern = Pattern.compile(
            "(\"minecraft\"\\s*:\\s*)\"[^\"]+\"",
            Pattern.MULTILINE
        );
        updated = minecraftPattern.matcher(updated).replaceAll(
            "$1\"" + targetMcVersion + "\""
        );

        Pattern fabricApiPattern = Pattern.compile(
            "(\"fabric-api\"\\s*:\\s*)\"[^\"]+\"",
            Pattern.MULTILINE
        );
        updated = fabricApiPattern.matcher(updated).replaceAll(
            "$1\"*\""
        );

        // "fabric" is an alternate id for fabric-api
        Pattern fabricPattern = Pattern.compile(
            "(\"fabric\"\\s*:\\s*)\"[^\"]+\"",
            Pattern.MULTILINE
        );
        updated = fabricPattern.matcher(updated).replaceAll(
            "$1\"*\""
        );

        updated = updated.replace("\"fabric-key-binding-api-v1\"", "\"fabric-key-mapping-api-v1\"");

        updated = relaxShimmedApiDependencies(updated);

        // Relax unknown strict API deps, then move non-core deps to "suggests" so a
        // missing optional API doesn't block load. Only minecraft/fabricloader/java stay
        // required.
        updated = moveBlockingDepsToSuggests(updated);
        updated = moveNonCoreDepsToSuggests(updated);

        // Fabric Loader sets the mod's Mixin compatibility from its loader floor, so the floor is kept.
        updated = new String(FabricMetadataCompat.keepLoaderFloor(
                updated.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                FabricMetadataCompat.loaderCeiling(targetMcVersion)), java.nio.charset.StandardCharsets.UTF_8);

        if (!updated.contains("\"retromod_transformed\"")) {
            updated = updated.replaceFirst(
                "\\}\\s*$",
                ",\n  \"custom\": {\n    \"retromod_transformed\": true,\n    \"original_mc_version\": \"" + originalVersion + "\",\n    \"target_mc_version\": \"" + targetMcVersion + "\"\n  }\n}"
            );
        }

        return updated;
    }

    /**
     * Replace the version constraint of every known shimmed API dependency with "*",
     * e.g. "cloth-config2": ">=6.0.0 <7.0.0" becomes "cloth-config2": "*".
     */
    private String relaxShimmedApiDependencies(String json) {
        String updated = json;
        int relaxedCount = 0;

        for (String modId : SHIMMED_API_MOD_IDS) {
            Pattern apiPattern = Pattern.compile(
                "(\"" + Pattern.quote(modId) + "\"\\s*:\\s*)\"[^\"]+\"",
                Pattern.MULTILINE
            );

            Matcher matcher = apiPattern.matcher(updated);
            if (matcher.find()) {
                String originalConstraint = matcher.group(0);
                String relaxed = matcher.replaceAll("$1\"*\"");

                if (!relaxed.equals(updated)) {
                    LOGGER.debug(RetromodLog.DETAIL, "  Relaxed API dependency: {} → \"*\" (Retromod has shims)", modId);
                    updated = relaxed;
                    relaxedCount++;
                }
            }
        }

        if (relaxedCount > 0) {
            LOGGER.debug(RetromodLog.DETAIL, "Relaxed {} third-party API version constraint(s)", relaxedCount);
        }

        return updated;
    }

    /**
     * Relax any unlisted dependency that carries an upper-bounded range (likely an API
     * pin that would block loading), e.g. a Cardinal Components sub-module. Replaces its
     * constraint with "*". Core deps and known shimmed APIs are left as-is.
     */
    private String moveBlockingDepsToSuggests(String json) {
        Set<String> keepStrict = Set.of(
            "minecraft", "fabricloader", "fabric-api", "fabric", "java"
        );

        String updated = json;

        // "modid": "...< ..." pairs: an upper bound that would reject newer versions.
        Pattern depPattern = Pattern.compile(
            "\"([a-z0-9_-]+)\"\\s*:\\s*\"([^\"]*<[^\"]+)\"",
            Pattern.MULTILINE
        );

        Matcher matcher = depPattern.matcher(updated);
        StringBuffer sb = new StringBuffer();

        while (matcher.find()) {
            String depId = matcher.group(1);
            String constraint = matcher.group(2);

            if (!keepStrict.contains(depId) && !SHIMMED_API_MOD_IDS.contains(depId)) {
                LOGGER.debug(RetromodLog.DETAIL, "  Relaxed unknown API dependency: {} (was: {})", depId, constraint);
                matcher.appendReplacement(sb, "\"" + depId + "\": \"*\"");
            }
        }
        matcher.appendTail(sb);

        return sb.toString();
    }

    /**
     * Move every non-core dependency from "depends" to "suggests" (via Gson), so a
     * missing or mismatched optional API doesn't block launch. Only minecraft,
     * fabricloader, java, and language adapters stay in "depends".
     */
    private String moveNonCoreDepsToSuggests(String json) {
        try {
            JsonSecurity.validate(json, MAX_METADATA_SIZE,
                    JsonSecurity.DEFAULT_MAX_DEPTH, "fabric.mod.json");
            com.google.gson.JsonObject root = com.google.gson.JsonParser.parseString(json).getAsJsonObject();

            Set<String> coreDeps = Set.of("minecraft", "fabricloader", "java");

            if (!root.has("depends") || !root.get("depends").isJsonObject()) {
                return json;
            }

            com.google.gson.JsonObject depends = root.getAsJsonObject("depends");
            com.google.gson.JsonObject suggests = root.has("suggests") && root.get("suggests").isJsonObject()
                ? root.getAsJsonObject("suggests")
                : new com.google.gson.JsonObject();

            List<String> toMove = new ArrayList<>();
            for (String key : depends.keySet()) {
                if (!coreDeps.contains(key) && !isLanguageAdapter(key)) {
                    toMove.add(key);
                }
            }

            if (toMove.isEmpty()) {
                return json;
            }

            for (String key : toMove) {
                suggests.add(key, depends.get(key));
                depends.remove(key);
                LOGGER.debug(RetromodLog.DETAIL, "  Moved dependency to suggests: {}", key);
            }

            root.add("suggests", suggests);

            com.google.gson.Gson gson = new com.google.gson.GsonBuilder()
                .setPrettyPrinting()
                .disableHtmlEscaping()
                .create();
            String result = gson.toJson(root);

            LOGGER.debug(RetromodLog.DETAIL, "Moved {} non-core dependencies from depends to suggests", toMove.size());
            return result;

        } catch (Exception e) {
            LOGGER.warn("Could not restructure dependencies (regex fallback): {}", e.getMessage());
            return json;
        }
    }

    /**
     * A language adapter constructs the mod's entrypoints, so without it the mod cannot start.
     * Left in "suggests", a missing adapter stops Fabric with "Could not find adapter" before the
     * game opens and before any crash report is written. Kept in "depends", Fabric names the
     * missing mod instead.
     */
    private static boolean isLanguageAdapter(String modId) {
        return modId.startsWith("fabric-language-");
    }

    /** Repackage the extracted directory back into a JAR. */
    private void repackageJar(Path sourceDir, Path outputJar, Path originalJar) throws IOException {
        repackageJar(sourceDir, Map.of(), outputJar, originalJar,
                originalJar.getFileName().toString(), 0, true);
    }

    /** Also writes {@code heldEntries}, the entries kept in memory beside {@code sourceDir}, under their own names. */
    private void repackageJar(Path sourceDir, Map<String, byte[]> heldEntries, Path outputJar, Path originalJar,
            String archiveKey, int depth, boolean processNestedArchives) throws IOException {
        Manifest manifest = null;
        try (JarFile original = new JarFile(originalJar.toFile())) {
            manifest = readBoundedManifest(original);
        } catch (Exception e) {
            // fall through to a default manifest
        }

        if (manifest == null) {
            manifest = new Manifest();
            manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        }
        manifest = JarSignatureSanitizer.sanitizeManifest(manifest);

        manifest.getMainAttributes().putValue("Retromod-Transformed", "true");
        manifest.getMainAttributes().putValue("Retromod-Target-Version",
                ZipSecurity.sanitizeManifestValue(targetMcVersion));
        // The runtime rows are part of the jar's translation identity; absent while it is off.
        String loaderApiIdentity = depth == 0 ? loaderApiIdentity() : null;
        if (loaderApiIdentity != null) {
            manifest.getMainAttributes().putValue(
                    com.retromod.loaderapi.LoaderApiRuntime.MANIFEST_ATTRIBUTE, loaderApiIdentity);
        }

        // Fabric Loader treats each nested JAR as a separate mod. Apply the same class,
        // resource, and helper processing recursively, while retaining the full parent path
        // in the synthetic key so common names such as library.jar cannot collide. They are
        // done before this jar's own embed, which takes their copy of a stand-in it hands them.
        if (processNestedArchives && depth < MAX_JIJ_DEPTH) {
            RetromodTransformer.NestedArchiveBudget nestedBudget =
                    RetromodTransformer.NestedArchiveBudget.defaults();
            try (var jijStream = Files.walk(sourceDir)) {
                for (Path jijJar : jijStream.filter(Files::isRegularFile)
                        .filter(path -> isNestedJarEntry(sourceDir.relativize(path).toString()
                                .replace(File.separator, "/")))
                        .toList()) {
                    String nestedEntry = sourceDir.relativize(jijJar).toString()
                            .replace(File.separator, "/");
                    String childKey = archiveKey + "!/" + nestedEntry;
                    processNestedJiJJar(
                            jijJar, childKey, depth + 1, nestedBudget);
                }
            }
        }

        // Fabric uses one Knot class loader for every mod. Keeping generated helpers at
        // their shared registration names lets an older transformed jar win class lookup
        // for every other mod. Relocate only the helpers this jar references, just as the
        // module-based loaders do, so their bytecode and listener types stay per-mod.
        // Only the outer jar links to the mods folder; every jar links to the jars it bundles.
        SyntheticEmbedder.embed(sourceDir, heldEntries, archiveKey, bytecodeTransformer,
                depth == 0 ? syntheticLibraries : SyntheticLibraries.NONE);
        if (SyntheticEmbedder.hasRegisteredSyntheticReferences(
                sourceDir, heldEntries, bytecodeTransformer)) {
            throw new IOException("could not relocate every generated compatibility class in "
                    + originalJar.getFileName());
        }
        // After the embed writes the link file, it names the required library mods this translation had no copy of.
        if (depth == 0) {
            SyntheticLibraries.recordUnreadLibraries(sourceDir, bytecodeTransformer.unreadRequiredLibraries());
        }

        Path parent = outputJar.toAbsolutePath().getParent();
        if (parent == null) throw new IOException("JAR output has no parent: " + outputJar);
        Files.createDirectories(parent);
        Path stagedJar = Files.createTempFile(parent,
                "." + outputJar.getFileName() + ".", ".tmp");
        try {
            try (JarOutputStream jos = new JarOutputStream(
                    Files.newOutputStream(stagedJar), manifest)) {

            // ZIP directory entries: package resources (ClassLoader.getResources) and classpath
            // scanners (Reflections - YungsApi @AutoRegister) silently find nothing without them.
            com.retromod.util.JarDirectoryEntries.writeAll(jos, sourceDir);
            // Files left in the source jar are copied last, and their folders are listed here.
            java.util.List<String> streamed = depth == 0 && streamedResources != null
                    && !streamedResources.isEmpty() ? streamedResources.remaining(sourceDir)
                    : java.util.List.of();
            com.retromod.util.JarDirectoryEntries.writeAllForNames(jos, streamed);
            com.retromod.util.JarDirectoryEntries.writeAllForNames(jos, heldEntries.keySet());

            // Populated lazily while processing mixin configs; modified class bytes are
            // written from here rather than re-read from disk.
            Map<String, byte[]> classLookupForStripping = null;

            // Strip broken mixin entries before writing classes, so the stripped
            // bytes are the ones that get packed.
            try (var preStream = Files.walk(sourceDir)) {
                for (Path file : preStream.filter(Files::isRegularFile).toList()) {
                    String entryName = sourceDir.relativize(file).toString()
                        .replace(File.separator, "/");
                    if (isMixinConfigFile(entryName)) {
                        try {
                            String json = readJsonFile(file, "Mixin config JSON");
                            if (classLookupForStripping == null) {
                                classLookupForStripping = buildClassLookup(sourceDir);
                            }
                            MixinCompatibilityTransformer mixinTransformer =
                                new MixinCompatibilityTransformer(RetromodTransformer.getInstance());
                            String transformed = mixinTransformer.transformMixinConfig(json, classLookupForStripping);
                            transformed = makeMixinConfigNonFatal(transformed);
                            Files.writeString(file, transformed, java.nio.charset.StandardCharsets.UTF_8);
                        } catch (Exception e) {
                            LOGGER.warn("Failed to process mixin config {}: {}", entryName, e.getMessage());
                        }
                    }
                }
            }

            // Strip refmap entries whose targets still contain class_/field_/method_
            // after remapping (they reference removed MC members).
            try (var refmapStream = Files.walk(sourceDir)) {
                for (Path file : refmapStream.filter(Files::isRegularFile).toList()) {
                    String entryName = sourceDir.relativize(file).toString()
                        .replace(File.separator, "/");
                    if (isRefmapResource(entryName)) {
                        try {
                            stripBrokenRefmapEntries(sourceDir, file);
                        } catch (Exception e) {
                            LOGGER.debug("Failed to process refmap {}: {}", entryName, e.getMessage());
                        }
                    }
                }
            }

            if (classLookupForStripping != null) {
                for (var entry : classLookupForStripping.entrySet()) {
                    Path classFile = sourceDir.resolve(entry.getKey());
                    if (Files.exists(classFile)) {
                        Files.write(classFile, entry.getValue());
                    }
                }
            }

            // Dedup entry names: a second putNextEntry for the same name throws
            // ZipException and aborts the transform. Collisions come from a source mod
            // that lists the same entry twice (case-insensitive FS too). First copy wins.
            Set<String> writtenEntries = new HashSet<>();

            try (var stream = Files.walk(sourceDir)) {
                for (Path file : stream.filter(Files::isRegularFile).toList()) {
                    String entryName = sourceDir.relativize(file).toString()
                        .replace(File.separator, "/");

                    // We wrote our own manifest.
                    if (entryName.equalsIgnoreCase("META-INF/MANIFEST.MF")) {
                        continue;
                    }
                    if (JarSignatureSanitizer.isSigningArtifact(entryName)) {
                        continue;
                    }

                    if (!writtenEntries.add(entryName)) {
                        LOGGER.warn("Skipping duplicate JAR entry from source: {} "
                                + "(the source mod's central directory lists this "
                                + "entry more than once - keeping the first copy)",
                                entryName);
                        continue;
                    }

                    JarEntry entry = new JarEntry(entryName);
                    jos.putNextEntry(entry);
                    Files.copy(file, jos);
                    jos.closeEntry();
                }
            }
            // Entries kept in memory follow under their exact names, after the same manifest and signature checks.
            for (Map.Entry<String, byte[]> held : heldEntries.entrySet()) {
                String name = held.getKey();
                if (name.equalsIgnoreCase("META-INF/MANIFEST.MF") || JarSignatureSanitizer.isSigningArtifact(name)
                        || !writtenEntries.add(name)) {
                    continue;
                }
                jos.putNextEntry(new JarEntry(name));
                jos.write(held.getValue());
                jos.closeEntry();
            }
            for (String name : streamed) {
                if (!writtenEntries.add(name)) continue;
                jos.putNextEntry(new JarEntry(name));
                streamedResources.copy(name, jos);
                jos.closeEntry();
            }
            }
            try (JarFile ignored = new JarFile(stagedJar.toFile())) {
                // Opening the completed archive validates its central directory.
            }
            moveReplacing(stagedJar, outputJar);
        } finally {
            Files.deleteIfExists(stagedJar);
        }
    }

    private static void moveReplacing(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    static void copyArchiveReplacingAtomically(Path source, Path target) throws IOException {
        ArchivePublication.copyReplacing(source, target);
    }

    /**
     * Drop refmap entries that still hold unresolved intermediary references
     * (class_/method_/field_), recording the mixin classes that used them.
     */
    private void stripBrokenRefmapEntries(Path sourceDir, Path refmapFile) throws IOException {
        // A pre-26.1 Fabric runtime resolves Mixin targets by intermediary name, so an
        // intermediary refmap entry is the working one there. Stripping it left every
        // accessor and injector without a target.
        if (!RetromodVersion.isUnobfuscatedTarget(targetMcVersion)) return;
        String content = readJsonFile(refmapFile, "Mixin refmap JSON");
        com.google.gson.JsonObject root = com.google.gson.JsonParser.parseString(content).getAsJsonObject();

        boolean changed = false;
        Set<String> brokenMixinClasses = new HashSet<>();

        for (String sectionName : List.of("mappings", "data")) {
            com.google.gson.JsonElement sectionEl = root.get(sectionName);
            if (sectionEl == null || !sectionEl.isJsonObject()) continue;

            com.google.gson.JsonObject section = sectionEl.getAsJsonObject();

            // "data" holds sub-sections like "intermediary"/"named".
            if ("data".equals(sectionName)) {
                for (String sub : new ArrayList<>(section.keySet())) {
                    if (!section.get(sub).isJsonObject()) continue;
                    com.google.gson.JsonObject subSection = section.getAsJsonObject(sub);
                    for (String mixinClass : new ArrayList<>(subSection.keySet())) {
                        if (!subSection.get(mixinClass).isJsonObject()) continue;
                        com.google.gson.JsonObject entries = subSection.getAsJsonObject(mixinClass);
                        for (String key : new ArrayList<>(entries.keySet())) {
                            String value = entries.get(key).getAsString();
                            if (containsUnresolvedIntermediary(key) || containsUnresolvedIntermediary(value)) {
                                brokenMixinClasses.add(mixinClass);
                                entries.remove(key);
                                changed = true;
                            }
                        }
                    }
                }
            } else {
                for (String mixinClass : new ArrayList<>(section.keySet())) {
                    if (!section.get(mixinClass).isJsonObject()) continue;
                    com.google.gson.JsonObject entries = section.getAsJsonObject(mixinClass);
                    for (String key : new ArrayList<>(entries.keySet())) {
                        String value = entries.get(key).getAsString();
                        if (containsUnresolvedIntermediary(key) || containsUnresolvedIntermediary(value)) {
                            brokenMixinClasses.add(mixinClass);
                            entries.remove(key);
                            changed = true;
                        }
                    }
                }
            }
        }

        if (changed) {
            com.google.gson.Gson gson = new com.google.gson.GsonBuilder()
                .setPrettyPrinting().disableHtmlEscaping().create();
            Files.writeString(refmapFile, gson.toJson(root));
            LOGGER.debug(RetromodLog.DETAIL, "Cleaned {} broken refmap entries for mixin classes: {}",
                brokenMixinClasses.size(), brokenMixinClasses);
        }
    }

    /** Repairs a nested library's Mixin, on bytes the class remap has already been through. */
    private static byte[] repairNestedMixin(
            com.retromod.mixin.MixinCompatibilityTransformer mixins, byte[] classBytes, String className) {
        try {
            byte[] out = mixins.stripBlocklistedHandlers(classBytes);
            return mixins.applyPostRemapRepairs(out);
        } catch (Throwable t) {
            LOGGER.debug("Could not repair the Mixin in JiJ class {}: {}", className, t.toString());
            return classBytes;
        }
    }

    /**
     * Whether a path looks like a mixin config JSON. Covers standard
     * (modid.mixins.json) and non-standard names (mixin.modid.json or
     * mixins.modid.json), plus configs under a "mixins/" directory.
     */
    private boolean isMixinConfigFile(String path) {
        if (isRefmapResource(path)) return false;
        String name = path.contains("/") ? path.substring(path.lastIndexOf('/') + 1) : path;
        if (name.endsWith(".mixins.json")) return true;
        if (name.endsWith("mixin.json")) return true;
        if (name.startsWith("mixin.") && name.endsWith(".json")) return true;
        if (name.startsWith("mixins.") && name.endsWith(".json")) return true;
        if (path.contains("mixins/") && name.endsWith(".json") && name.contains("mixin")) return true;
        return false;
    }

    /** Whether a refmap key/value still holds an unresolved intermediary reference. */
    private boolean containsUnresolvedIntermediary(String s) {
        if (s == null) return false;
        return s.contains("class_") || s.contains("field_") || s.contains("method_");
    }

    /**
     * Make a mixin config non-fatal: "required": false plus "injectors":
     * {"defaultRequire": 0}. @Accessor/@Invoker against removed members would
     * otherwise crash, and @Accessor has no per-annotation require flag.
     */
    private String makeMixinConfigNonFatal(String json) {
        try {
            JsonSecurity.validate(json, JsonSecurity.DEFAULT_MAX_BYTES,
                    JsonSecurity.DEFAULT_MAX_DEPTH, "Mixin config JSON");
            com.google.gson.JsonObject root = com.google.gson.JsonParser.parseString(json).getAsJsonObject();

            root.addProperty("required", false);

            com.google.gson.JsonObject injectors = root.has("injectors") && root.get("injectors").isJsonObject()
                ? root.getAsJsonObject("injectors")
                : new com.google.gson.JsonObject();
            injectors.addProperty("defaultRequire", 0);
            root.add("injectors", injectors);

            com.google.gson.Gson gson = new com.google.gson.GsonBuilder()
                .setPrettyPrinting().disableHtmlEscaping().create();
            String result = gson.toJson(root);
            LOGGER.debug("Set mixin config to non-fatal (required=false, defaultRequire=0)");
            return result;
        } catch (Exception e) {
            LOGGER.warn("Failed to make mixin config non-fatal: {}", e.getMessage());
            return json;
        }
    }

    /**
     * Process a nested JiJ mod JAR: extract, transform bytecode, make mixin configs
     * non-fatal, clean refmaps, repack.
     */
    private boolean processNestedJiJJar(Path jijJar, String syntheticKey, int depth,
            RetromodTransformer.NestedArchiveBudget nestedBudget) throws IOException {
        if (depth > MAX_JIJ_DEPTH) return false;
        String name = jijJar.getFileName().toString();
        // A bundled jar that lists an entry twice keeps one copy of each, so every step below can read it.
        NestedJarEntries.withSingleEntries(jijJar, syntheticKey);
        nestedBudget.reserve(0, syntheticKey);
        if (NestedArchivePolicy.shouldPreserve(jijJar, nestedBudget, syntheticKey)) {
            LOGGER.debug("Keeping bundled provider JAR unchanged: {}", name);
            return false;
        }
        // A bundled library is built for whatever its own metadata says, read before it is rewritten.
        com.retromod.resources.MigrationContext resources = resourceContext(jijJar, true);
        Path tempDir = WorkFolder.createTempDirectory("retromod-jij-");
        try {
                Map<String, byte[]> heldEntries = extractJar(jijJar, tempDir, nestedBudget);

                boolean modified = false;

                // Built here rather than reused, because it snapshots the redirects registered so far.
                var nestedMixins = new com.retromod.mixin.MixinCompatibilityTransformer(
                        bytecodeTransformer);

                com.retromod.shim.fabric.Pre1_20_5ArmorMaterialBridge.renameInLegacyJar(
                        bytecodeTransformer, tempDir);
                com.retromod.shim.common.LegacyEquipmentBridge.renameInLegacyJar(bytecodeTransformer, tempDir);

                // Transform class files (intermediary→Mojang remapping)
                Map<String, byte[]> hierarchyClassLookup = buildClassLookup(tempDir);
                heldEntries.forEach((entryName, bytes) -> {
                    if (entryName.endsWith(".class")) hierarchyClassLookup.put(entryName, bytes);
                });
                // The lookup is keyed by entry path, but the transformer asks by internal name. The
                // library's registry ids are indexed from all its classes before any is rewritten.
                try (var hierarchyScope = bytecodeTransformer.pushJarClassBytesProvider(
                            internalName -> hierarchyClassLookup.get(internalName + ".class"));
                     var registryIds = bytecodeTransformer.pushJarRegistryIds(
                            bytecodeTransformer.indexJarRegistryIds(hierarchyClassLookup.values()));
                     var openedFinals = bytecodeTransformer.pushJarOpenedFinals(
                            com.retromod.shim.common.OpenedFinalMethods.read(tempDir, targetMcVersion));
                     var classStream = Files.walk(tempDir)) {
                    for (Path file : classStream.filter(f -> f.toString().endsWith(".class")).toList()) {
                        String className = tempDir.relativize(file).toString()
                            .replace(File.separator, "/").replace(".class", "");
                        try {
                            byte[] original = Files.readAllBytes(file);
                            byte[] repaired = transformNestedClass(nestedMixins, original, className);
                            if (repaired != original) {
                                Files.write(file, repaired);
                                modified = true;
                            }
                        } catch (Exception e) {
                            // The class ships untranslated, so log it at a level users see.
                            LOGGER.warn("Could not transform class {} in nested jar {} ({}: {})",
                                    className, syntheticKey, e.getClass().getSimpleName(),
                                    e.getMessage());
                        }
                    }
                    // Classes kept in memory take the same pass, and their new bytes replace the held ones.
                    for (Map.Entry<String, byte[]> held : heldEntries.entrySet()) {
                        if (!held.getKey().endsWith(".class")) continue;
                        String className = held.getKey().substring(0, held.getKey().length() - ".class".length());
                        try {
                            byte[] repaired = transformNestedClass(nestedMixins, held.getValue(), className);
                            if (repaired != held.getValue()) {
                                held.setValue(repaired);
                                modified = true;
                            }
                        } catch (Exception e) {
                            LOGGER.warn("Could not transform class {} in nested jar {} ({}: {})",
                                    className, syntheticKey, e.getClass().getSimpleName(),
                                    e.getMessage());
                        }
                    }
                }

                if (depth < MAX_JIJ_DEPTH) {
                    try (var nestedStream = Files.walk(tempDir)) {
                        for (Path childJar : nestedStream.filter(Files::isRegularFile)
                                .filter(path -> isNestedJarEntry(tempDir.relativize(path).toString()
                                        .replace(File.separator, "/")))
                                .toList()) {
                            String childEntry = tempDir.relativize(childJar).toString()
                                    .replace(File.separator, "/");
                            String childKey = syntheticKey + "!/" + childEntry;
                            if (processNestedJiJJar(
                                    childJar, childKey, depth + 1, nestedBudget)) {
                                modified = true;
                            }
                        }
                    }
                }
                // A pre-26.1 host keeps intermediary refmaps, so only the targets of repaired handlers move.
                if (!RetromodPreLaunch.isUnobfuscatedTarget(targetMcVersion) && retargetRefmaps(tempDir) > 0) {
                    modified = true;
                }

                // Pre-26.1 hosts reach nested jars only through this method, so their data and
                // assets need the same migration as the outer mod's. It runs before the embed, as
                // on every other path, so no converter reads Retromod's embedded classes as the
                // library's own.
                if (com.retromod.resources.ModResourceMigrations.migrateDirectory(
                        tempDir, resources) > 0) {
                    modified = true;
                }

                // An old mixin hook on a method the host moved goes into a new mixin of the library's own.
                if (com.retromod.mixin.MixinRelocations.applyToDirectory(tempDir, bytecodeTransformer) > 0) {
                    modified = true;
                }
                // As for the outer mod, a reference the host still lacks goes to a rebuilt old-shape member.
                if (OldShapeRelink.applyToDirectory(tempDir, bytecodeTransformer, "fabric", targetMcVersion) > 0) {
                    modified = true;
                }

                // Fabric Loader treats a JiJ as a separate mod, but it still shares Knot's
                // class space. Give each nested entry its own helper copies after its classes
                // have received redirects. The outer jar name plus entry path stays stable and
                // distinguishes common nested names such as library.jar across parent mods.
                int embedded = SyntheticEmbedder.embed(tempDir, heldEntries, syntheticKey, bytecodeTransformer,
                        SyntheticLibraries.NONE);
                if (SyntheticEmbedder.hasRegisteredSyntheticReferences(
                        tempDir, heldEntries, bytecodeTransformer)) {
                    LOGGER.warn("Keeping nested JAR {} unchanged because its generated "
                            + "compatibility classes could not be relocated", name);
                    return false;
                }
                if (embedded > 0) {
                    modified = true;
                    LOGGER.debug(RetromodLog.DETAIL, "  Embedded {} referenced synthetic class(es) in JiJ {}",
                            embedded, name);
                }

                Path nestedModJson = tempDir.resolve("fabric.mod.json");
                if (Files.exists(nestedModJson)) {
                    String before = Files.readString(nestedModJson);
                    updateFabricModJson(tempDir);
                    if (!before.equals(Files.readString(nestedModJson))) {
                        modified = true;
                    }
                }

                // Patch mixin configs to be non-fatal
                try (var mixinStream = Files.walk(tempDir)) {
                    for (Path file : mixinStream.filter(Files::isRegularFile).toList()) {
                        String entryName = tempDir.relativize(file).toString()
                            .replace(File.separator, "/");
                        if (isMixinConfigFile(entryName)) {
                            try {
                                String json = readJsonFile(file, "Mixin config JSON");
                                Map<String, byte[]> jijClassLookup = buildClassLookup(tempDir);
                                MixinCompatibilityTransformer mixinTransformer =
                                    new MixinCompatibilityTransformer(RetromodTransformer.getInstance());
                                String transformed = mixinTransformer.transformMixinConfig(json, jijClassLookup);
                                transformed = makeMixinConfigNonFatal(transformed);
                                Files.writeString(file, transformed, java.nio.charset.StandardCharsets.UTF_8);
                                modified = true;
                                LOGGER.debug(RetromodLog.DETAIL, "  Patched JiJ mixin config: {} in {}", entryName, name);
                            } catch (Exception e) {
                                LOGGER.warn("Failed to process JiJ mixin config {}: {}", entryName, e.getMessage());
                            }
                        }
                    }
                }

                // Clean refmaps
                try (var refmapStream = Files.walk(tempDir)) {
                    for (Path file : refmapStream.filter(Files::isRegularFile).toList()) {
                        String entryName = tempDir.relativize(file).toString()
                            .replace(File.separator, "/");
                        if (isRefmapResource(entryName)) {
                            try {
                                stripBrokenRefmapEntries(tempDir, file);
                                modified = true;
                            } catch (Exception e) {
                                LOGGER.debug("Failed to process JiJ refmap {}: {}", entryName, e.getMessage());
                            }
                        }
                    }
                }

                // Repack the JiJ JAR if we modified anything
                if (modified) {
                    Manifest manifest = null;
                    Path manifestFile = tempDir.resolve("META-INF/MANIFEST.MF");
                    if (Files.exists(manifestFile)) {
                        manifest = readBoundedManifest(manifestFile);
                    }
                    if (manifest == null) {
                        manifest = new Manifest();
                        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
                    }
                    manifest = JarSignatureSanitizer.sanitizeManifest(manifest);

                    Path tempJar = Files.createTempFile(jijJar.getParent(),
                            "." + name + ".", ".tmp");
                    try {
                        try (JarOutputStream jos = new JarOutputStream(
                                Files.newOutputStream(tempJar), manifest)) {
                            // ZIP directory entries: package resources (ClassLoader.getResources) and classpath
                            // scanners (Reflections - YungsApi @AutoRegister) silently find nothing without them.
                            com.retromod.util.JarDirectoryEntries.writeAll(jos, tempDir);
                            com.retromod.util.JarDirectoryEntries.writeAllForNames(jos, heldEntries.keySet());
                            Set<String> writtenEntries = new HashSet<>();
                            try (var stream = Files.walk(tempDir)) {
                                for (Path file : stream.filter(Files::isRegularFile).toList()) {
                                    String entryName = tempDir.relativize(file).toString()
                                        .replace(File.separator, "/");
                                    if (entryName.equalsIgnoreCase("META-INF/MANIFEST.MF")) continue;
                                    if (JarSignatureSanitizer.isSigningArtifact(entryName)) continue;
                                    writtenEntries.add(entryName);
                                    JarEntry entry = new JarEntry(entryName);
                                    jos.putNextEntry(entry);
                                    Files.copy(file, jos);
                                    jos.closeEntry();
                                }
                            }
                            // Entries kept in memory follow under their exact names.
                            for (Map.Entry<String, byte[]> held : heldEntries.entrySet()) {
                                String entryName = held.getKey();
                                if (entryName.equalsIgnoreCase("META-INF/MANIFEST.MF")) continue;
                                if (JarSignatureSanitizer.isSigningArtifact(entryName)) continue;
                                if (!writtenEntries.add(entryName)) continue;
                                jos.putNextEntry(new JarEntry(entryName));
                                jos.write(held.getValue());
                                jos.closeEntry();
                            }
                        }
                        try (JarFile ignored = new JarFile(tempJar.toFile())) {
                            // Validate the staged central directory before replacing the child.
                        }
                        moveReplacing(tempJar, jijJar);
                    } finally {
                        Files.deleteIfExists(tempJar);
                    }
                    LOGGER.debug(RetromodLog.DETAIL, "  Repacked JiJ mod: {}", name);
                    return true;
                }
        } finally {
            deleteRecursively(tempDir);
        }
        return false;
    }

    /** Runs a nested jar's class pass on one class: mixin annotations, the remap, then the mixin repairs. */
    private byte[] transformNestedClass(com.retromod.mixin.MixinCompatibilityTransformer nestedMixins,
            byte[] original, String className) {
        byte[] preRemap = nestedMixins.transformMixinClass(original);
        byte[] transformed = bytecodeTransformer.transformClass(
                preRemap != null ? preRemap : original, className);
        byte[] current = transformed != null
                ? transformed
                : (preRemap != null ? preRemap : original);
        // A bundled library ships its own mixins, which need the same repairs
        // as the mod's or they cannot resolve their targets.
        return repairNestedMixin(nestedMixins, current, className);
    }

    /** Map of class name to class bytes, for mixin analysis. */
    private Map<String, byte[]> buildClassLookup(Path sourceDir) {
        Map<String, byte[]> lookup = new HashMap<>();
        try (var stream = Files.walk(sourceDir)) {
            for (Path file : stream.filter(f -> f.toString().endsWith(".class")).toList()) {
                String name = sourceDir.relativize(file).toString().replace(File.separator, "/");
                lookup.put(name, Files.readAllBytes(file));
            }
        } catch (IOException e) {
            LOGGER.warn("Failed to build class lookup: {}", e.getMessage());
        }
        return lookup;
    }

    /** Delete a directory and its contents. */
    private void deleteRecursively(Path dir) {
        try {
            if (Files.exists(dir)) {
                try (var stream = Files.walk(dir)) {
                    stream.sorted((a, b) -> b.toString().length() - a.toString().length())
                        .forEach(p -> {
                            try {
                                Files.delete(p);
                            } catch (IOException ignored) {}
                        });
                }
            }
        } catch (IOException ignored) {}
    }

    /** Whether a mod JAR has already been transformed by Retromod. */
    public static boolean isAlreadyTransformed(Path jarPath) {
        try {
            validateArchiveInput(jarPath);
            try (JarFile jar = new JarFile(jarPath.toFile())) {
                Manifest manifest = readBoundedManifest(jar);
                if (manifest != null) {
                    String transformed = manifest.getMainAttributes().getValue("Retromod-Transformed");
                    if ("true".equals(transformed)) {
                        return true;
                    }
                }

                ZipEntry entry = jar.getEntry("fabric.mod.json");
                if (entry != null) {
                    String content = readUtf8Metadata(jar, entry);
                    return content.contains("\"retromod_transformed\"");
                }
            }

        } catch (Exception e) {
            // treat as not transformed
        }

        return false;
    }

    private static Manifest readBoundedManifest(JarFile jar) throws IOException {
        JarEntry manifestEntry = jar.getJarEntry(JarFile.MANIFEST_NAME);
        if (manifestEntry == null) return null;
        try (InputStream input = jar.getInputStream(manifestEntry)) {
            byte[] bytes = ZipSecurity.safeReadAllBytes(input, MAX_METADATA_SIZE);
            return new Manifest(new ByteArrayInputStream(bytes));
        }
    }

    private static Manifest readBoundedManifest(Path manifestFile) throws IOException {
        try (InputStream input = Files.newInputStream(manifestFile)) {
            byte[] bytes = ZipSecurity.safeReadAllBytes(input, MAX_METADATA_SIZE);
            return new Manifest(new ByteArrayInputStream(bytes));
        }
    }

    private static String readJsonFile(Path path, String description) throws IOException {
        return JsonSecurity.readUtf8(path, JsonSecurity.DEFAULT_MAX_BYTES,
                JsonSecurity.DEFAULT_MAX_DEPTH, description);
    }

    /** Whether debug mode is on in {@code config/retromod/config.json}. */
    private static boolean isDebugEnabled() {
        return isDebugEnabled(RetromodConfig.CONFIG_PATH);
    }

    /** Explicit-path overload for bounded config-read coverage. */
    static boolean isDebugEnabled(Path configPath) {
        return RetromodConfig.getBooleanIfPresent(configPath, "debug", false);
    }

    /** Checks a transformed mod for references that are missing from the current game. */
    void debugScanTransformedMod(Path transformedJar, String modName) {
        try {
            LOGGER.info("Checking transformed references in {}", modName);

            Set<String> modClasses = new HashSet<>();
            Set<String> referencedClasses = new LinkedHashSet<>();
            Map<String, Set<String>> referencedMethods = new LinkedHashMap<>();
            Map<String, Set<String>> referencedFields = new LinkedHashMap<>();
            Map<String, Set<String>> referencedCtors = new LinkedHashMap<>();

            try (JarFile jar = new JarFile(transformedJar.toFile())) {
                // First pass: mod-internal class names.
                var entries = jar.entries();
                while (entries.hasMoreElements()) {
                    JarEntry entry = entries.nextElement();
                    if (entry.getName().endsWith(".class") && !entry.isDirectory()) {
                        modClasses.add(entry.getName().replace(".class", ""));
                    }
                }

                // Second pass: external references from bytecode.
                entries = jar.entries();
                while (entries.hasMoreElements()) {
                    JarEntry entry = entries.nextElement();
                    if (!entry.getName().endsWith(".class") || entry.isDirectory()) continue;

                    try (InputStream is = jar.getInputStream(entry)) {
                        ClassReader cr = new ClassReader(is);
                        cr.accept(new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public void visit(int version, int access, String name,
                                              String signature, String superName, String[] interfaces) {
                                if (superName != null) referencedClasses.add(superName);
                                if (interfaces != null) {
                                    for (String iface : interfaces) referencedClasses.add(iface);
                                }
                            }

                            @Override
                            public MethodVisitor visitMethod(int access, String name,
                                                             String desc, String signature,
                                                             String[] exceptions) {
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitMethodInsn(int opcode, String owner,
                                                                String mName, String mDesc,
                                                                boolean isInterface) {
                                        referencedClasses.add(owner);
                                        referencedMethods
                                            .computeIfAbsent(owner, k -> new LinkedHashSet<>())
                                            .add(mName + mDesc);
                                        if ("<init>".equals(mName)) {
                                            referencedCtors
                                                .computeIfAbsent(owner, k -> new LinkedHashSet<>())
                                                .add(mDesc);
                                        }
                                    }

                                    @Override
                                    public void visitFieldInsn(int opcode, String owner,
                                                               String fName, String fDesc) {
                                        referencedClasses.add(owner);
                                        referencedFields
                                            .computeIfAbsent(owner, k -> new LinkedHashSet<>())
                                            .add(fName);
                                    }

                                    @Override
                                    public void visitTypeInsn(int opcode, String type) {
                                        if (type != null && !type.startsWith("[")) {
                                            referencedClasses.add(type);
                                        }
                                    }
                                };
                            }
                        }, ClassReader.SKIP_DEBUG);
                    } catch (Exception e) {
                        // One unreadable class should not hide problems in the rest of the mod.
                    }
                }

                debugScanMixinTargets(jar, modName);
            }

            int issueCount = 0;

            // These classes come from Java or libraries bundled with Minecraft.
            String[] safeLibraryPrefixes = {
                "java/", "javax/", "jdk/", "sun/",
                com.retromod.util.HostLibraryNames.GSON_PACKAGE + "/", "com/google/common/",
                com.retromod.util.HostLibraryNames.SLF4J_PACKAGE + "/", "org/apache/logging/",
                "org/apache/commons/", "org/objectweb/asm/", "org/lwjgl/",
                "io/netty/", "com/mojang/",
                "it/unimi/dsi/fastutil/", "org/joml/",
                "net/fabricmc/loader/", "net/fabricmc/api/",
                "net/fabricmc/fabric/",
                "com/retromod/",
            };

            for (String cls : referencedClasses) {
                if (modClasses.contains(cls)) continue;
                if (isSafeLibrary(cls, safeLibraryPrefixes)) continue;
                if (!canResolveClass(cls)) {
                    LOGGER.info("Reference check for {}: class {} was not found in Minecraft {}",
                            modName, cls.replace('/', '.'), targetMcVersion);
                    issueCount++;
                }
            }

            for (var entry : referencedMethods.entrySet()) {
                String owner = entry.getKey();
                if (modClasses.contains(owner)) continue;
                if (isSafeLibrary(owner, safeLibraryPrefixes)) continue;
                // A missing owner class was already logged above.
                if (!canResolveClass(owner)) continue;

                for (String nameDesc : entry.getValue()) {
                    int descStart = nameDesc.indexOf('(');
                    if (descStart < 0) continue;
                    String mName = nameDesc.substring(0, descStart);
                    String mDesc = nameDesc.substring(descStart);
                    if (!canResolveMethod(owner, mName, mDesc)) {
                        LOGGER.info("Reference check for {}: method {}.{} was not found in "
                                        + "Minecraft {}",
                                modName, owner.replace('/', '.'), mName, targetMcVersion);
                        issueCount++;
                    }
                }
            }

            for (var entry : referencedFields.entrySet()) {
                String owner = entry.getKey();
                if (modClasses.contains(owner)) continue;
                if (isSafeLibrary(owner, safeLibraryPrefixes)) continue;
                if (!canResolveClass(owner)) continue;

                for (String fieldName : entry.getValue()) {
                    if (!canResolveField(owner, fieldName)) {
                        LOGGER.info("Reference check for {}: field {}.{} was not found in "
                                        + "Minecraft {}",
                                modName, owner.replace('/', '.'), fieldName, targetMcVersion);
                        issueCount++;
                    }
                }
            }

            // A class that exists but has no constructor of the invoked arity is a mismatch.
            for (var entry : referencedCtors.entrySet()) {
                String owner = entry.getKey();
                if (modClasses.contains(owner)) continue;
                if (isSafeLibrary(owner, safeLibraryPrefixes)) continue;
                if (!canResolveClass(owner)) continue;

                for (String desc : entry.getValue()) {
                    if (!canResolveMethod(owner, "<init>", desc)) {
                        int paramCount = countParameters(desc);
                        LOGGER.info("Reference check for {}: constructor {} with {} {} was not "
                                        + "found in Minecraft {}",
                                modName, owner.replace('/', '.'), paramCount,
                                paramCount == 1 ? "parameter" : "parameters", targetMcVersion);
                        issueCount++;
                    }
                }
            }

            if (issueCount == 0) {
                LOGGER.info("Reference check finished for {}. No problems were found.", modName);
            } else {
                LOGGER.info("Reference check finished for {}. Found {} possible {}.",
                        modName, issueCount, issueCount == 1 ? "problem" : "problems");
            }

        } catch (Exception e) {
            LOGGER.info("Could not finish the reference check for {}: {}",
                    modName, e.getMessage());
        }
    }

    /**
     * Log mixin target classes (from the mod's mixin configs) that don't resolve on
     * the runtime classpath; such targets crash when the mixin framework applies them.
     */
    private void debugScanMixinTargets(JarFile jar, String modName) {
        try {
            ZipEntry fabricJson = jar.getEntry("fabric.mod.json");
            if (fabricJson == null) return;

            String content = readUtf8Metadata(jar, fabricJson);
            var matcher = Pattern.compile("\"mixins\"\\s*:\\s*\\[([^]]*)]").matcher(content);
            if (!matcher.find()) return;

            String mixinsArray = matcher.group(1);
            var configMatcher = Pattern.compile("\"([^\"]+\\.json)\"").matcher(mixinsArray);

            while (configMatcher.find()) {
                String configName = configMatcher.group(1);
                ZipEntry configEntry = jar.getEntry(configName);
                if (configEntry == null) continue;

                String configContent = readUtf8Metadata(jar, configEntry);

                // Bytecode contains the full @Mixin targets. The config can still reveal explicit
                // Minecraft class names without another class pass.
                var targetMatcher = Pattern.compile("\"(net\\.minecraft\\.[^\"]+)\"").matcher(configContent);
                while (targetMatcher.find()) {
                    String target = targetMatcher.group(1);
                    String internal = target.replace('.', '/');
                    if (!canResolveClass(internal)) {
                        LOGGER.info("Reference check for {}: Mixin target {} was not found in "
                                        + "Minecraft {}",
                                modName, target, targetMcVersion);
                    }
                }
            }
        } catch (Exception e) {
            // This optional check must not interrupt the actual transformation.
        }
    }

    /** Whether a class name starts with any always-present library prefix. */
    private static boolean isSafeLibrary(String className, String[] prefixes) {
        for (String prefix : prefixes) {
            if (className.startsWith(prefix)) return true;
        }
        return false;
    }

    /** Whether the internal-named class loads against the runtime classpath. */
    private static boolean canResolveClass(String internalName) {
        try {
            String dotName = internalName.replace('/', '.');
            Class.forName(dotName, false, FabricModTransformer.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException | NoClassDefFoundError e) {
            return false;
        } catch (Exception e) {
            // SecurityException/LinkageError etc.: assume resolvable to avoid false positives
            return true;
        }
    }

    /**
     * Best-effort method resolution by name and parameter count, walking supers and
     * interfaces. No descriptor type parsing (it would force recursive class loading).
     */
    private static boolean canResolveMethod(String ownerInternal, String name, String desc) {
        try {
            String dotName = ownerInternal.replace('/', '.');
            Class<?> cls = Class.forName(dotName, false, FabricModTransformer.class.getClassLoader());
            int paramCount = countParameters(desc);

            if ("<init>".equals(name)) {
                for (var ctor : cls.getDeclaredConstructors()) {
                    if (ctor.getParameterCount() == paramCount) return true;
                }
                Class<?> sup = cls.getSuperclass();
                while (sup != null) {
                    for (var ctor : sup.getDeclaredConstructors()) {
                        if (ctor.getParameterCount() == paramCount) return true;
                    }
                    sup = sup.getSuperclass();
                }
                return false;
            }

            Class<?> current = cls;
            while (current != null) {
                for (var m : current.getDeclaredMethods()) {
                    if (m.getName().equals(name) && m.getParameterCount() == paramCount) {
                        return true;
                    }
                }
                current = current.getSuperclass();
            }
            for (var iface : cls.getInterfaces()) {
                for (var m : iface.getMethods()) {
                    if (m.getName().equals(name) && m.getParameterCount() == paramCount) {
                        return true;
                    }
                }
            }
            return false;
        } catch (ClassNotFoundException | NoClassDefFoundError e) {
            return true; // missing class already reported in the class check
        } catch (Exception e) {
            return true; // avoid false positives
        }
    }

    /** Whether the class (or a superclass) declares a field of this name. */
    private static boolean canResolveField(String ownerInternal, String fieldName) {
        try {
            String dotName = ownerInternal.replace('/', '.');
            Class<?> cls = Class.forName(dotName, false, FabricModTransformer.class.getClassLoader());
            Class<?> current = cls;
            while (current != null) {
                try {
                    current.getDeclaredField(fieldName);
                    return true;
                } catch (NoSuchFieldException e) {
                    current = current.getSuperclass();
                }
            }
            return false;
        } catch (ClassNotFoundException | NoClassDefFoundError e) {
            return true; // missing class already reported
        } catch (Exception e) {
            return true; // avoid false positives
        }
    }

    /**
     * Count parameters in an ASM method descriptor; "(ILjava/lang/String;D)V" is 3.
     */
    private static int countParameters(String desc) {
        int count = 0;
        int i = 1; // skip '('
        while (i < desc.length() && desc.charAt(i) != ')') {
            char c = desc.charAt(i);
            if (c == 'L') {
                int end = desc.indexOf(';', i);
                if (end < 0) break; // malformed (no ';'): indexOf+1 would loop forever
                i = end + 1;
                count++;
            } else if (c == '[') {
                i++; // array dimension marker
            } else {
                i++; // primitive
                count++;
            }
        }
        return count;
    }
}
