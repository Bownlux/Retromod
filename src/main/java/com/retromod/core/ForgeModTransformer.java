/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. MIT License.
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
import java.util.function.BinaryOperator;
import java.util.jar.*;
import java.util.zip.*;
import java.util.regex.*;

/** Transforms Forge and NeoForge mods to work on newer Minecraft versions. */
public class ForgeModTransformer {

    private static final Logger LOGGER = LoggerFactory.getLogger("Retromod-ForgeTransform");

    /** Per-entry and total extracted size caps (zip-bomb guard). */
    private static final long MAX_ENTRY_SIZE = ZipSecurity.DEFAULT_MAX_ENTRY_SIZE;
    // A nested jar's cap; the outer jar uses its ArchiveLimits allowance.
    private static final long MAX_TOTAL_SIZE = ZipSecurity.DEFAULT_MAX_TOTAL_SIZE;
    private static final int MAX_ENTRY_COUNT = 100_000;
    /** Loader metadata cap. These files are parsed as text and should stay small. */
    private static final long MAX_METADATA_SIZE = 2L * 1024 * 1024;

    /**
     * Forge/NeoForge mod IDs for APIs Retromod shims. A restrictive versionRange
     * on these in mods.toml would block the mod, so we relax the constraint since
     * the bytecode is already transformed.
     */
    private static final Set<String> SHIMMED_API_MOD_IDS = Set.of(
        "mekanism", "mekanismapi",
        "ae2", "appliedenergistics2",
        "botania", "botania_api",
        "create",
        "thermal", "thermal_foundation", "thermal_expansion", "cofh_core",
        "curios", "curiosapi",
        "baubles",
        "jei", "just_enough_items",
        "nei",
        "jade", "waila", "wthit",
        "cloth_config", "cloth-config",
        "geckolib", "geckolib3", "geckolib4",
        "architectury",
        "patchouli",
        "autoreglib"
    );

    /** Matches a TOML {@code modId = "..."} assignment; find()-based so inline comments don't defeat it. */
    private static final Pattern MOD_ID_PATTERN = Pattern.compile("modId\\s*=\\s*\"([^\"]+)\"");

    /** Button/widget superclasses that gained MC 26.1's abstract {@code extractContents}. */
    private static final Set<String> BUTTON_SUPERCLASSES = Set.of(
        "net/minecraft/client/gui/components/Button",
        "net/minecraft/client/gui/components/AbstractButton",
        "net/minecraft/client/gui/components/AbstractWidget"
    );

    private final String targetMcVersion;
    private final RetromodTransformer bytecodeTransformer;
    private final MixinCompatibilityTransformer mixinTransformer;
    /** Libraries translated before the current jar, whose stand-in copies it may reuse. */
    private SyntheticLibraries syntheticLibraries = SyntheticLibraries.NONE;
    // The outer jar's assets and data that stay in the source jar while it is translated, or null.
    private com.retromod.resources.StreamedJarResources streamedResources;
    /** The Minecraft version the jar in the class pass was built for, outer or bundled. */
    private String classPassSourceVersion;
    /** Whether this translation removed client-only code or stood in for it, which marks its jar as made for a dedicated server. */
    private final java.util.concurrent.atomic.AtomicBoolean strippedForServer =
            new java.util.concurrent.atomic.AtomicBoolean();

    public ForgeModTransformer(String targetMcVersion) {
        this.targetMcVersion = targetMcVersion;
        this.bytecodeTransformer = RetromodTransformer.getInstance();
        this.mixinTransformer = new MixinCompatibilityTransformer(bytecodeTransformer);
    }

    /**
     * Transform a Forge or NeoForge mod JAR. Returns the transformed JAR path,
     * or null if it failed or was skipped.
     */
    public Path transformMod(Path sourceJar, Path outputDir) throws IOException {
        return transformMod(sourceJar, outputDir, SyntheticLibraries.NONE);
    }

    /**
     * Transforms a jar that may build on {@code libraries}, the translated jars handled before it.
     * It reuses their copies of the stand-in classes their APIs take, so calls across the two jars
     * link.
     */
    public Path transformMod(Path sourceJar, Path outputDir, SyntheticLibraries libraries)
            throws IOException {
        return transform(sourceJar, outputDir, libraries, false);
    }

    /**
     * Like {@link #transformMod}, but a failed translation is thrown, so the in-place cache can
     * record its reason and retry a disk error.
     */
    public Path translateOrThrow(Path sourceJar, Path outputDir, SyntheticLibraries libraries)
            throws IOException {
        return transform(sourceJar, outputDir, libraries, true);
    }

    private Path transform(Path sourceJar, Path outputDir, SyntheticLibraries libraries,
            boolean throwFailure) throws IOException {
        // SRG ids a Forge mod carries mean what they meant in its own version (see
        // RetromodTransformer.registerSrgVersionDrift), so the remap needs that version.
        String sourceVersion = extractMinecraftVersion(sourceJar);
        bytecodeTransformer.setSrgSourceVersion(sourceVersion);
        bytecodeTransformer.setModSourceVersion(sourceVersion);
        bytecodeTransformer.setModSourceJar(sourceJar);
        SyntheticLibraries previousLibraries = syntheticLibraries;
        syntheticLibraries = libraries == null ? SyntheticLibraries.NONE : libraries;
        try {
            return transformModForItsVersion(sourceJar, outputDir, sourceVersion, throwFailure);
        } finally {
            syntheticLibraries = previousLibraries;
            bytecodeTransformer.setSrgSourceVersion(null);
            bytecodeTransformer.setModSourceVersion(null);
        }
    }

    private Path transformModForItsVersion(Path sourceJar, Path outputDir, String modMcVersion,
            boolean throwFailure) throws IOException {
        String originalName = sourceJar.getFileName().toString();
        String baseName = originalName.replace(".jar", "");
        // When a mod ships no module-info, NeoForge/Forge derive the JPMS module
        // name from the jar filename; spaces or odd chars break the derived
        // module's reads and the mod can't resolve core MC classes (#47).
        String safeBaseName = baseName.replaceAll("[^A-Za-z0-9._-]", "_");
        String outputName = safeBaseName + "-retromod.jar";
        Path outputJar = outputDir.resolve(outputName);

        LOGGER.debug(RetromodLog.DETAIL, "Checking Forge/NeoForge mod: {}", originalName);

        validateArchiveInput(sourceJar);
        strippedForServer.set(false);
        classPassSourceVersion = modMcVersion;

        // Honor mod-author opt-out (META-INF/retromod-opt-out marker).
        if (com.retromod.util.OptOutCheck.isOptedOut(sourceJar)) {
            com.retromod.util.OptOutCheck.logSkipped(sourceJar);
            Path passthrough = outputDir.resolve(originalName);
            copyArchiveReplacingAtomically(sourceJar, passthrough);
            return passthrough;
        }

        if (targetMcVersion.equals(modMcVersion)) {
            LOGGER.debug(RetromodLog.DETAIL, "  {} is already for MC {} - no transformation needed", originalName, targetMcVersion);
            Path directCopy = outputDir.resolve(originalName);
            copyArchiveReplacingAtomically(sourceJar, directCopy);
            return directCopy;
        }

        // Reuse a previous run's output when source + Retromod version + loader all
        // match. The key mirrors the AOT cache; the loader is folded in because the
        // transform differs by host. (adapted from Sinytra Connector (MIT))
        String cacheKey = transformCacheKey(sourceJar);
        if (cacheKey != null && isCacheUpToDate(outputJar, cacheKey)
                && !syntheticLibraries.isStale(outputJar)) {
            LOGGER.debug(RetromodLog.DETAIL, "  {} is up to date in the transform cache - reusing {}",
                    originalName, outputName);
            return outputJar;
        }
        // Stale or absent: drop any previous output + sidecar so we do not read a partial one.
        invalidateCache(outputJar);

        LOGGER.debug(RetromodLog.DETAIL, "Transforming Forge/NeoForge mod: {} -> {}", originalName, outputName);

        // Extract, transform the bytecode, patch mods.toml or neoforge.mods.toml, and repackage,
        // as FabricModTransformer does with fabric.mod.json.
        Path tempDir = WorkFolder.createTempDirectory("retromod-forge-");

        com.retromod.util.ArchiveLimits.Scope admitted = null;
        try {
            // A jar over 1 GB passes the archive check first; one over 25 GB waits for approval.
            admitted = ArchiveAdmission.admit(sourceJar);
            streamedResources = com.retromod.resources.StreamedJarResources.open(sourceJar);
            Map<String, byte[]> heldEntries = extractJar(sourceJar, tempDir);
            // Read from the original classes: on 1.21+ hosts the class pass turns Forge's @Mod
            // into NeoForge's, and a leftover neoforge.mods.toml would then look current.
            boolean staleNeoForgeToml = ForgeTomlChoice.hasStaleNeoForgeToml(tempDir);

            com.retromod.mixin.MixinRefmapRepairIndex refmapRepairs =
                    collectRefmapRepairs(tempDir);
            // Read from the original classes, before the class pass redirects Rarity.create.
            java.util.List<com.retromod.shim.forge.LegacyRarityBridge.Extension> rarities =
                    com.retromod.shim.forge.LegacyRarityBridge.hostNeedsDeclarations()
                            ? com.retromod.shim.forge.LegacyRarityBridge.scan(tempDir) : java.util.List.of();
            int classesTransformed = transformClasses(tempDir, refmapRepairs, heldEntries);
            LOGGER.debug(RetromodLog.DETAIL, "Transformed {} class files", classesTransformed);

            int refmapsTransformed = transformRefmaps(tempDir);
            if (refmapsTransformed > 0) {
                LOGGER.debug(RetromodLog.DETAIL, "Transformed {} Mixin refmap(s)", refmapsTransformed);
            }

            makeMixinConfigsNonFatal(tempDir);
            stripAccessWideners(tempDir);
            sanitizeAccessTransformer(tempDir);
            stripMixinSyntheticPackage(tempDir);
            stripBundledMixinExtras(tempDir);
            GeckoLib3Coexistence.relocateDemoPackage(tempDir);
            // Before the embed, so the injected registration call pulls the modifier in. The
            // banner pattern tags are data, so the shared resource migration below writes them.
            com.retromod.shim.forge.LegacyBiomeLoadingBridge.wire(tempDir, bytecodeTransformer);

            // The mod's own resources and data, through the same converters every path runs. The
            // source version is read from the source jar, which still holds the original metadata.
            // This runs before the embed, as on the CLI and AOT paths, so the converters that read
            // classes see the mod's own and not Retromod's embedded copies.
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
            OldShapeRelink.applyToDirectory(tempDir, bytecodeTransformer, hostLoaderName(), targetMcVersion);
            // Patch metadata in nested Jar-in-Jar deps. A bundled dep carries its
            // own mods.toml with a stale minecraft versionRange Forge would reject.
            // They are done before this mod's embed, which takes their copy of a stand-in it hands them.
            int jijPatched = patchJarInJarMetadata(tempDir, 1,
                    RetromodTransformer.NestedArchiveBudget.defaults(), originalName);
            if (jijPatched > 0) {
                LOGGER.debug(RetromodLog.DETAIL, "Patched metadata in {} JIJ dependencies", jijPatched);
            }
            // Embed registered synthetic classes this mod references under a
            // unique-per-mod Retromod package (split-package-safe) and redirect
            // the mod's references there.
            int synthetics = SyntheticEmbedder.embed(tempDir, heldEntries, sourceJar.getFileName().toString(),
                    bytecodeTransformer, syntheticLibraries);
            // A failed embed leaves classes naming stand-ins no jar holds, so refuse the jar as
            // Fabric does instead of publishing one that stops with NoClassDefFoundError.
            if (SyntheticEmbedder.hasRegisteredSyntheticReferences(tempDir, heldEntries, bytecodeTransformer)) {
                throw new IOException("Could not place every generated compatibility class inside "
                        + originalName + ". The 'Synthetic embedding skipped' warning in the log "
                        + "names the cause; please report it with the log.");
            }
            if (synthetics > 0) {
                LOGGER.debug(RetromodLog.DETAIL, "Embedded {} referenced synthetic class(es)", synthetics);
            }
            // After the embed writes the link file, it names the required library mods this translation had no copy of.
            SyntheticLibraries.recordUnreadLibraries(tempDir, bytecodeTransformer.unreadRequiredLibraries());
            addClientStandIns(tempDir, sourceJar.getFileName().toString());
            // A shaded library's stale descriptor left at the root makes Forge refuse the whole jar.
            ModuleInfoRepair.dropInvalid(tempDir, originalName);

            // 1.12.2 mods ship only mcmod.info and modern Forge/NeoForge never scans them;
            // synthesize a mods.toml (#79). promoteToNeoForgeToml below renames it on NeoForge.
            generateTomlFromMcmodInfo(tempDir);

            updateModsToml(tempDir, "META-INF/mods.toml");
            updateModsToml(tempDir, "META-INF/neoforge.mods.toml");
            boolean promotedToml = promoteToNeoForgeToml(tempDir, staleNeoForgeToml);
            // NeoForge 1.21.9 and newer never read the manifest's MixinConfigs, so the toml names them.
            TomlMixinConfigs.listInDirectory(tempDir, targetMcVersion, promotedToml, modMcVersion);
            // NeoForge adds enum values only from metadata it reads before the game starts.
            com.retromod.shim.forge.LegacyRarityBridge.declareInJar(tempDir,
                    tempDir.resolve("META-INF/neoforge.mods.toml"), rarities);

            // Stamp the manifest so runtime code can tell a Retromod-brought mod from a
            // native one (#14/#46). The Fabric path already stamps Retromod-Transformed.
            stampTransformedManifest(tempDir, originalName);

            repackageJar(tempDir, heldEntries, outputJar, streamedResources);
            LOGGER.debug(RetromodLog.DETAIL, "Created transformed mod: {}", outputJar.getFileName());

            // Record the cache sidecar for this exact source + version + loader so a later
            // launch can skip the whole extract/transform when nothing changed.
            if (cacheKey != null) {
                writeCacheSidecar(outputJar, cacheKey);
            }

            if (TransformVerifier.isEnabled()) {
                TransformVerifier.verifyAndReport(outputJar, originalName, targetMcVersion);
            }

            return outputJar;

        } catch (ArchiveAdmission.HeldException held) {
            // The decision already logged what the player can do, so no stack trace follows.
            if (throwFailure) throw held;
            return null;
        } catch (Exception e) {
            // The throwable goes to the log, so the failing launch shows the class and stack trace.
            LOGGER.error("Failed to transform {}", originalName, e);
            if (throwFailure) throw e;
            return null;
        } finally {
            closeStreamedResources();
            if (admitted != null) admitted.close();
            try (var walk = Files.walk(tempDir)) {
                walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                    try { Files.delete(p); } catch (Exception ignored) {}
                });
            }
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

    /** The loader this Forge-family host runs, as the old-shape relink names it. */
    private static String hostLoaderName() {
        return com.retromod.util.McReflect.isNeoForge() ? "neoforge" : "forge";
    }

    /** The resource migration context for one jar on this Forge or NeoForge host. */
    private com.retromod.resources.MigrationContext resourceContext(Path sourceJar, boolean nested) {
        return com.retromod.resources.MigrationContext.builder(targetMcVersion)
                .source(com.retromod.resources.SourceVersionResolver.inspect(sourceJar))
                .targetLoader(com.retromod.util.McReflect.isNeoForge()
                        ? com.retromod.resources.MigrationContext.Loader.NEOFORGE
                        : com.retromod.resources.MigrationContext.Loader.FORGE)
                .equipmentAssets(com.retromod.shim.common.LegacyEquipmentBridge
                        .isRegistered(bytecodeTransformer))
                .nested(nested)
                .build();
    }

    /** Read the minecraft version a Forge/NeoForge mod JAR targets, or null. */
    private String extractMinecraftVersion(Path jarPath) throws IOException {
        validateArchiveInput(jarPath);
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            String metadata = ForgeTomlChoice.metadataEntry(jar);
            ZipEntry entry = metadata == null ? null : jar.getEntry(metadata);

            if (entry != null) {
                String toml = readUtf8Metadata(jar, entry);
                // A finite range that holds the host can hide a build for the release before it; the detector's rule decides.
                String older = ModVersionDetector.olderBuildInsideRange(jarPath,
                        ModVersionDetector.minecraftVersionRange(toml), targetMcVersion);
                if (older != null) {
                    return older;
                }
                String declared = minecraftDependencyVersion(toml);
                if (declared != null) {
                    return declared;
                }
            }
        }
        // Without a minecraft dependency, read the version as the CLI, AOT and in-place paths do.
        // Another dependency's range is not a Minecraft version: forge [47.1.0,) read as 47.1.0 put
        // a 1.20.1 mod past every limited redirect and gave its SRG ids their newest names.
        return com.retromod.resources.SourceVersionResolver.resolve(jarPath);
    }

    private static final Pattern MINECRAFT_MOD_ID = Pattern.compile("modId\\s*=\\s*\"minecraft\"");
    private static final Pattern RANGE_LOWER_BOUND =
            Pattern.compile("versionRange\\s*=\\s*\"[\\[(]?\\s*([0-9][0-9.]*)");
    private static final Pattern LOWER_BOUND = Pattern.compile("^[\\[(]?\\s*([0-9][0-9.]*)");

    /**
     * The lower bound of the {@code minecraft} dependency's range, or null without one.
     *
     * <p>The first range in the file is often another dependency's. GeckoLib 3 declares
     * {@code forge [40.0,)} first and Archipelago Additions declares {@code iobaddons [1.1d,)},
     * which read as Minecraft "40.0" and "1.1". The SRG drift table then picked the wrong name for
     * an id whose meaning changed, such as {@code m_7366_} (#311).
     */
    static String minecraftDependencyVersion(String toml) {
        for (String block : toml.split("(?=\\[\\[dependencies\\.)")) {
            if (!block.startsWith("[[dependencies.") || !MINECRAFT_MOD_ID.matcher(block).find()) {
                continue;
            }
            Matcher range = RANGE_LOWER_BOUND.matcher(block);
            if (range.find()) {
                return range.group(1).replaceAll("\\.$", "");
            }
        }
        // The inline form, such as Zoomify's dependencies.zoomify = [{modId = 'minecraft', ...}].
        for (ModsTomlEntries.Entry entry : ModsTomlEntries.inlineDependencies(toml)) {
            String range = entry.get("versionRange");
            Matcher lower = range == null ? null : LOWER_BOUND.matcher(range);
            if ("minecraft".equals(entry.get("modId")) && lower != null && lower.find()) {
                return lower.group(1).replaceAll("\\.$", "");
            }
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
     * Extract JAR with zip-bomb protection based on bytes read, not the declared
     * entry size. See {@link FabricModTransformer#extractJar}.
     */
    Map<String, byte[]> extractJar(Path jarPath, Path outputDir) throws IOException {
        long maxTotal = com.retromod.util.ArchiveLimits.maxTotalBytes();
        Set<String> entryNames = new HashSet<>();
        var caseSafe = new com.retromod.util.CaseSafeExtraction(String.valueOf(jarPath.getFileName()));
        var classBytes = new com.retromod.util.ArchiveLimits.ClassBytes(String.valueOf(jarPath.getFileName()));
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            var entries = jar.entries();
            long totalSize = 0;
            int totalEntries = 0;
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                if (++totalEntries > MAX_ENTRY_COUNT) {
                    throw new IOException("Mod archive contains more than "
                            + MAX_ENTRY_COUNT + " entries: " + jarPath.getFileName());
                }
                String name = ZipSecurity.safeEntryName(entry.getName());
                String canonicalName = ZipSecurity.canonicalEntryName(name);
                // A merged fat jar repeats folder entries, which carry no content.
                if (!ZipSecurity.firstSighting(entryNames, canonicalName, entry.isDirectory(),
                        () -> "Mod archive contains a duplicate normalized entry: " + name)) {
                    continue;
                }
                Path outputPath = ZipSecurity.safeResolve(outputDir, name);

                if (entry.isDirectory()) {
                    // A folder that differs only in case from an earlier one gets its entry back from the files under it.
                    if (caseSafe.claim(canonicalName)) Files.createDirectories(outputPath);
                } else if (streamedResources != null && name.equals(canonicalName)
                        && com.retromod.resources.StreamedJarResources.leftInSourceJar(canonicalName, entry.getSize())) {
                    // Left in the source jar and copied at repackaging; its declared size counts now.
                    streamedResources.add(canonicalName);
                    totalSize += entry.getSize();
                    if (totalSize > maxTotal) {
                        throw FabricModTransformer.totalExceeded(jarPath, maxTotal, totalSize);
                    }
                } else {
                    // On macOS and Windows a path that differs only in case from an earlier one is the
                    // same file, so such an entry stays in memory instead (M.class beside m.class).
                    boolean onDisk = caseSafe.claim(canonicalName);
                    if (onDisk) Files.createDirectories(outputPath.getParent());
                    long writtenBytes;
                    // No file in the folder passes 128 MiB, or 32 MiB for a class, since steps read them whole.
                    long readLimit = com.retromod.util.ArchiveLimits.entryLimit(name, maxTotal - totalSize);
                    try (InputStream is = jar.getInputStream(entry)) {
                        writtenBytes = onDisk ? copyBounded(is, outputPath, readLimit, name)
                                : caseSafe.hold(canonicalName, is, readLimit);
                    }
                    totalSize += writtenBytes;
                    if (totalSize > maxTotal) {
                        throw FabricModTransformer.totalExceeded(jarPath, maxTotal, totalSize);
                    }
                    classBytes.add(name, writtenBytes);
                }
            }
        }
        return caseSafe.held();
    }

    /** Extract one nested archive, charging the whole sibling and recursion tree; returns the entries kept in memory. */
    Map<String, byte[]> extractNestedJar(Path jarPath, Path outputDir,
            RetromodTransformer.NestedArchiveBudget budget, String archiveKey)
            throws IOException {
        validateArchiveInput(jarPath);
        Set<String> entryNames = new HashSet<>();
        var caseSafe = new com.retromod.util.CaseSafeExtraction(archiveKey);
        var classBytes = new com.retromod.util.ArchiveLimits.ClassBytes(archiveKey);
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            var entries = jar.entries();
            long totalSize = 0;
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                String name = ZipSecurity.safeEntryName(entry.getName());
                String canonicalName = ZipSecurity.canonicalEntryName(name);
                String qualifiedName = archiveKey + "!/" + name;
                // A repeated folder entry carries no content, so it is skipped.
                if (!ZipSecurity.firstSighting(entryNames, canonicalName, entry.isDirectory(),
                        () -> "duplicate nested JAR entry: " + qualifiedName)) {
                    continue;
                }
                Path outputPath = ZipSecurity.safeResolve(outputDir, name);

                if (entry.isDirectory()) {
                    budget.reserve(0, qualifiedName);
                    if (caseSafe.claim(canonicalName)) Files.createDirectories(outputPath);
                } else {
                    // As in the outer jar, a path that differs only in case from an earlier one stays in memory.
                    boolean onDisk = caseSafe.claim(canonicalName);
                    if (onDisk) Files.createDirectories(outputPath.getParent());
                    long allowance = budget.beginRead(
                            com.retromod.util.ArchiveLimits.entryLimit(name, MAX_ENTRY_SIZE), qualifiedName);
                    long writtenBytes;
                    try (InputStream input = jar.getInputStream(entry)) {
                        writtenBytes = onDisk ? copyBounded(input, outputPath, allowance, qualifiedName)
                                : caseSafe.hold(canonicalName, input, allowance);
                    }
                    budget.completeRead(allowance, writtenBytes);
                    totalSize += writtenBytes;
                    if (totalSize > MAX_TOTAL_SIZE) {
                        throw new IOException("ZIP total extracted size exceeds limit ("
                                + MAX_TOTAL_SIZE + " bytes) - possible zip bomb (decompressed "
                                + totalSize + " bytes so far)");
                    }
                    classBytes.add(name, writtenBytes);
                }
            }
        }
        return caseSafe.held();
    }

    /** @see FabricModTransformer#copyBounded */
    private static long copyBounded(InputStream is, Path target, long maxBytes,
                                     String entryNameForError) throws IOException {
        return ZipSecurity.copyBounded(is, target, maxBytes, entryNameForError);
    }

    // Package-private for ForgeFrameMergeTest, which pins the frames this rebuilds.
    int transformClasses(Path dir) throws IOException {
        return transformClasses(dir, com.retromod.mixin.MixinRefmapRepairIndex.empty(), Map.of());
    }

    private int transformClasses(Path dir, com.retromod.mixin.MixinRefmapRepairIndex refmapRepairs,
            Map<String, byte[]> heldEntries) throws IOException {
        // Before the snapshot, so the class pass and its hierarchy see the renamed interface.
        com.retromod.shim.fabric.Pre1_20_5MojangArmorMaterialBridge.renameInLegacyJar(bytecodeTransformer, dir);
        com.retromod.shim.common.LegacyEquipmentBridge.renameInLegacyJar(bytecodeTransformer, dir);
        com.retromod.shim.common.LegacyEnchantmentBridge.renameInLegacyJar(bytecodeTransformer, dir);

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
        // Handlers another class of the mod calls or references, which the subscriber guard keeps.
        final java.util.Set<String> handlerReferences = com.retromod.shim.forge.NeoForgeAutoSubscriberGuard
                .methodsReferencedAcrossClasses(originalClasses.values());
        final boolean preFlatteningJar = isPreFlatteningForgeJar(dir, originalClasses.values());
        // NeoForge's dist cleaner never sees these markers, so a dedicated server removes @OnlyIn(CLIENT)
        // members itself and stamps the jar, which keeps it off clients (see ForgeDistCleaner.markersFor).
        final com.retromod.shim.forge.ForgeDistCleaner.Markers clientOnlyMarkers =
                com.retromod.shim.forge.ForgeDistCleaner.markersFor(com.retromod.util.McReflect.isNeoForge(),
                        EnvironmentDetector.isDedicatedServer(), System.getProperties(), classPassSourceVersion);

        // Classes are independent and the redirect tables are safe to read in parallel.
        final java.util.concurrent.atomic.AtomicInteger counter =
                new java.util.concurrent.atomic.AtomicInteger();

        // Rebuilding a frame needs the mod's own class hierarchy, and those classes are not on the
        // transform classpath. Without this a branch between two of the mod's own types is typed as
        // Object, and the JVM rejects the method as soon as that value is passed somewhere that
        // wants a specific type. The Fabric pass has always done this; Forge and NeoForge did not.
        // The jar's bundled libraries come along, since a join can name two of their types.
        bytecodeTransformer.setJarClassBytesProvider(BundledJarClasses.attach(
                originalClasses::get, BundledJarClasses.fromDirectory(dir)));
        bytecodeTransformer.setLinkedLibraries(syntheticLibraries);
        // A block filled into a static field of one class can be registered by another, so the
        // jar's registry ids are indexed from all its classes before any is transformed.
        bytecodeTransformer.setJarRegistryIds(
                bytecodeTransformer.indexJarRegistryIds(originalClasses.values()));
        // A final host method the jar's own access transformer opens can still be overridden.
        bytecodeTransformer.setJarOpenedFinals(com.retromod.shim.common.OpenedFinalMethods.read(dir, targetMcVersion));
        // Calls that bridges add to the @Mod constructors are decided from the whole jar first.
        final com.retromod.shim.forge.ModConstructorHooks.JarHooks constructorHooks =
                com.retromod.shim.forge.ModConstructorHooks.forJar(bytecodeTransformer, originalClasses.values());
        // One class's pass, shared by the files on disk and the classes kept in memory; true when it changed.
        final ClassPass pass = (className, out, companions) -> {
            byte[] original = originalClasses.get(className);

            // Mixin selectors are annotation text. Repair them before the ordinary class
            // remap, then apply descriptor-sensitive repairs after Mojang names exist.
            byte[] cleaned = com.retromod.shim.forge.ForgeDistCleaner.stripClientOnly(original, clientOnlyMarkers);
            if (cleaned != original) strippedForServer.set(true);
            byte[] preMixin = mixinTransformer.transformMixinClass(cleaned);
            byte[] preStripped = mixinTransformer.stripBlocklistedHandlers(preMixin);
            // GUI migration needs the old GuiGraphics owner, before the class redirect.
            if (com.retromod.shim.common.Gui2DTransformMigration.appliesOnHost(
                    com.retromod.core.RetromodVersion.TARGET_MC_VERSION)) {
                preStripped = com.retromod.shim.common.Gui2DTransformMigration.migrate(preStripped);
            }
            if (preFlatteningJar) {
                preStripped = com.retromod.shim.forge.Forge1122FluidBridge
                        .renameSharedFluidTypes(preStripped);
            }
            byte[] transformed = bytecodeTransformer.transformClass(preStripped, className);
            // Keep the ValueIO repair in the same post-remap position on every loader.
            if (transformed != null) {
                transformed = mixinTransformer.applyPostRemapRepairs(
                        transformed, refmapRepairs);
            }
            // Before the subscriber strip below, so a class the @Mod constructor subscribes gets no companion.
            if (constructorHooks != null) transformed = constructorHooks.apply(transformed);
            // These helpers inspect the class and leave unrelated versions unchanged. A
            // one-handler subscriber's companion is written now, before the embed.
            transformed = com.retromod.shim.forge.ForgeEventBusSynthetics.stripLenientAutoSubscriber(
                    transformed, companions);
            transformed = com.retromod.shim.forge.NeoForgeAutoSubscriberGuard.apply(transformed,
                    bytecodeTransformer.getSyntheticClasses()::containsKey, handlerReferences::contains);
            // The same for a listener added with a lambda, which links its event when the call runs.
            transformed = com.retromod.shim.forge.NeoForgeRemovedEventListeners
                    .apply(transformed, bytecodeTransformer.getSyntheticClasses()::containsKey);
            transformed = com.retromod.shim.forge.LegacyTradeBridge.watchHandlers(transformed);
            transformed = com.retromod.shim.forge.LegacyWorldgenBridge.guardOverworldInjection(transformed);
            transformed = com.retromod.shim.forge.Forge1122LifecycleSynthetics
                    .upgradeLegacyModClass(transformed);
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
        };
        try {
            com.retromod.core.parallel.RetromodExecutors.parallelForEach(classFiles, classFile -> {
                try {
                    String className = dir.relativize(classFile).toString()
                        .replace(".class", "")
                        .replace(File.separator, "/");
                    if (pass.run(className, bytes -> Files.write(classFile, bytes),
                            (name, bytes) -> writeCompanion(dir, heldEntries, originalClasses, className, name, bytes))) {
                        counter.incrementAndGet();
                    }
                } catch (Exception e) {
                    LOGGER.warn("Could not transform class: {} ({}: {})",
                            classFile.getFileName(), e.getClass().getSimpleName(), e.getMessage());
                }
            });
            // Classes kept in memory take the same pass, and their new bytes replace the held ones.
            for (Map.Entry<String, byte[]> held : java.util.List.copyOf(heldEntries.entrySet())) {
                String className = com.retromod.util.CaseSafeExtraction.className(held.getKey());
                if (className == null) continue;
                try {
                    if (pass.run(className, bytes -> heldEntries.put(held.getKey(), bytes),
                            (name, bytes) -> writeCompanion(dir, heldEntries, originalClasses, className, name, bytes))) {
                        counter.incrementAndGet();
                    }
                } catch (Exception e) {
                    LOGGER.warn("Could not transform class: {} ({}: {})",
                            held.getKey(), e.getClass().getSimpleName(), e.getMessage());
                }
            }
        } finally {
            // A nested jar transforms through this same method, so the provider and the registry ids
            // have to be dropped again, or the inner jar's would answer for the outer one's classes.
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

    /** The class pass for one class, writing to {@code out}; true when the class changed. */
    @FunctionalInterface
    private interface ClassPass {
        boolean run(String className, ClassOutput out, java.util.function.BiConsumer<String, byte[]> companions)
                throws IOException;
    }

    /** Writes the companion of {@code owner}'s one static event handler beside it, unless the jar has that name. */
    private static void writeCompanion(Path dir, Map<String, byte[]> heldEntries, Map<String, byte[]> jarClasses,
                                       String owner, String name, byte[] bytes) {
        // Only the owner's own companion, so a class whose internal name differs from its path writes nothing.
        if (!name.equals(com.retromod.shim.forge.ForgeEventBusSynthetics.companionName(owner))) return;
        if (jarClasses.containsKey(name)) {
            LOGGER.warn("{} already has a class named {}, so its one event handler will not run on EventBus 7",
                    owner, name);
            return;
        }
        // A class kept in memory keeps its companion there too, since the two share its letter case.
        if (heldEntries.containsKey(owner + ".class")) {
            heldEntries.put(name + ".class", bytes);
            return;
        }
        try {
            Files.write(dir.resolve(name + ".class"), bytes);
        } catch (IOException e) {
            LOGGER.warn("Could not write {}, so the event handler of {} will not run: {}", name, owner, e.toString());
        }
    }

    private int transformRefmaps(Path dir) throws IOException {
        int changed = 0;
        try (var files = Files.walk(dir)) {
            for (Path refmap : files.filter(Files::isRegularFile)
                    .filter(path -> isRefmapResource(path.getFileName().toString()))
                    .toList()) {
                String original = readJsonFile(refmap, "Mixin refmap JSON");
                String transformed = MixinRefmapRemapper.remapForgeSelectorsWithRepairs(
                        original, mixinTransformer).json();
                // The classes are already repaired, so an entry can follow the handler a repair retyped.
                transformed = com.retromod.mixin.MixinRefmapTargetRepair.apply(transformed,
                        com.retromod.mixin.MixinRefmapTargetRepair.classesIn(dir),
                        bytecodeTransformer.getFuzzyResolver());
                if (!original.equals(transformed)) {
                    Files.writeString(refmap, transformed);
                    changed++;
                }
            }
        }
        return changed;
    }

    /** Build one immutable handler plan for this archive before its classes run in parallel. */
    private com.retromod.mixin.MixinRefmapRepairIndex collectRefmapRepairs(Path dir) {
        com.retromod.mixin.MixinRefmapRepairIndex repairs =
                com.retromod.mixin.MixinRefmapRepairIndex.empty();
        try (var files = Files.walk(dir)) {
            for (Path refmap : files.filter(Files::isRegularFile)
                    .filter(path -> isRefmapResource(path.getFileName().toString()))
                    .toList()) {
                MixinRefmapRemapper.RemapResult result =
                        MixinRefmapRemapper.remapForgeSelectorsWithRepairs(
                                readJsonFile(refmap, "Mixin refmap JSON"), mixinTransformer);
                repairs = repairs.merge(result.repairs());
            }
        } catch (Exception e) {
            LOGGER.debug("Could not prepare refmap-aware Mixin repairs: {}", e.getMessage());
        }
        return repairs;
    }

    static boolean isRefmapResource(String name) {
        if (name == null) return false;
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".json") && lower.contains("refmap");
    }

    /** Max Jar-in-Jar nesting depth Retromod recurses through. */
    private static final int MAX_JIJ_DEPTH = 4;

    /** Patch metadata in every nested Jar-in-Jar dep. Returns the count patched. */
    private int patchJarInJarMetadata(Path dir) throws IOException {
        return patchJarInJarMetadata(dir, 1,
                RetromodTransformer.NestedArchiveBudget.defaults(),
                dir.getFileName().toString());
    }

    private int patchJarInJarMetadata(Path dir, int depth,
            RetromodTransformer.NestedArchiveBudget budget, String archiveKey)
            throws IOException {
        Path jarjarDir = dir.resolve("META-INF/jarjar");
        if (!Files.isDirectory(jarjarDir)) {
            return 0;
        }

        int patched = 0;
        try (var entries = Files.list(jarjarDir)) {
            var jijList = entries.filter(p -> p.toString().endsWith(".jar"))
                    .sorted()
                    .toList();
            for (Path jijJar : jijList) {
                String nestedKey = archiveKey + "!/META-INF/jarjar/" + jijJar.getFileName();
                if (patchSingleJijJar(jijJar, depth, budget, nestedKey)) {
                    patched++;
                }
            }
        }
        return patched;
    }

    /**
     * Transform a single Jar-in-Jar library: extract, rewrite bytecode with the
     * outer mod's transformer, patch metadata, recurse into its own bundled jars,
     * and repack over the original. Returns true if the jar was rewritten, false
     * for a pure library with nothing to do (#95).
     */
    private boolean patchSingleJijJar(Path jijJar, int depth) throws IOException {
        return patchSingleJijJar(jijJar, depth,
                RetromodTransformer.NestedArchiveBudget.defaults(),
                jijJar.getFileName().toString());
    }

    private boolean patchSingleJijJar(Path jijJar, int depth,
            RetromodTransformer.NestedArchiveBudget budget, String archiveKey)
            throws IOException {
        // A bundled jar that lists an entry twice keeps one copy of each, so every step below can read it.
        NestedJarEntries.withSingleEntries(jijJar, archiveKey);
        budget.reserve(0, archiveKey);
        if (NestedArchivePolicy.shouldPreserve(jijJar, budget, archiveKey)) {
            LOGGER.debug("Keeping bundled provider JAR unchanged: {}", jijJar.getFileName());
            return false;
        }
        Path tempDir = WorkFolder.createTempDirectory("retromod-jij-");
        try {
            Map<String, byte[]> heldEntries = extractNestedJar(jijJar, tempDir, budget, archiveKey);
            // Read before the class pass rewrites @Mod, from the tree the nested budget covers.
            boolean staleNeoForgeToml = ForgeTomlChoice.hasStaleNeoForgeToml(tempDir);
            com.retromod.mixin.MixinRefmapRepairIndex refmapRepairs =
                    collectRefmapRepairs(tempDir);
            // A bundled library keeps the version it was built for, or the outer jar's when it names none.
            String outerVersion = classPassSourceVersion;
            String nestedVersion = extractMinecraftVersion(jijJar);
            classPassSourceVersion = nestedVersion != null ? nestedVersion : outerVersion;
            int classesTransformed;
            // And it is checked against the library mods its own metadata requires, not the outer mod's.
            try (var requirements = bytecodeTransformer.requireLibrariesOfNestedJar(jijJar)) {
                classesTransformed = transformClasses(tempDir, refmapRepairs, heldEntries);
            } finally {
                classPassSourceVersion = outerVersion;
            }
            int refmapsTransformed = transformRefmaps(tempDir);
            boolean accessTransformerNormalized = sanitizeAccessTransformer(tempDir);
            // A bundled library loads as its own module, so its copy of the package splits the same way.
            boolean strippedSynthetic = stripsMixinSyntheticPackage(targetMcVersion)
                    && stripMixinSyntheticEntries(tempDir);
            // A bundled mod loads its own @Mod class and data, so it gets its own biome modifier,
            // and its banner tags come from the resource migration below. The calls the biome
            // wiring adds pull in synthetics, which marks the jar changed.
            com.retromod.shim.forge.LegacyBiomeLoadingBridge.wire(tempDir, bytecodeTransformer);
            // A bundled library is built for whatever its own metadata says, and the jar on disk
            // is still the original until it is repackaged below. Migrated before the embed, like
            // the outer mod, so no converter reads Retromod's embedded classes as the library's.
            int dataMigrated = com.retromod.resources.ModResourceMigrations.migrateDirectory(
                    tempDir, resourceContext(jijJar, true));
            // As for the outer mod, an old mixin hook on a moved method goes into a new mixin of the library's own.
            int relocatedMixins = com.retromod.mixin.MixinRelocations.applyToDirectory(tempDir, bytecodeTransformer);
            // As for the outer mod, a reference the host still lacks goes to a rebuilt old-shape member.
            int relinked = OldShapeRelink.applyToDirectory(tempDir, bytecodeTransformer, hostLoaderName(), targetMcVersion);
            // The jars this library bundles come first, so its embed can take their copy of a stand-in it hands them.
            int nestedPatched = depth < MAX_JIJ_DEPTH
                    ? patchJarInJarMetadata(tempDir, depth + 1, budget, archiveKey)
                    : 0;
            // A bundled library loads as its own mod file, so it needs its own copy of every
            // synthetic its rewritten classes now name, exactly like the outer mod. The key carries
            // the parent path, as on the CLI and AOT paths, so two parents bundling different
            // libraries under one file name never export the same embedded package.
            int synthetics = SyntheticEmbedder.embed(tempDir, heldEntries, archiveKey, bytecodeTransformer,
                    SyntheticLibraries.NONE);
            // As on the Fabric, CLI, and AOT nested paths, a library whose stand-ins could not be
            // relocated keeps its original bytes, so one bundled jar does not fail the whole mod.
            if (SyntheticEmbedder.hasRegisteredSyntheticReferences(tempDir, heldEntries, bytecodeTransformer)) {
                LOGGER.warn("Keeping bundled JAR {} unchanged because its generated compatibility "
                        + "classes could not be relocated", archiveKey);
                return false;
            }
            // A bundled library loads as its own mod file, so it holds its own stand-ins.
            int clientStandIns = addClientStandIns(tempDir, archiveKey);
            boolean droppedModuleInfo = ModuleInfoRepair.dropInvalid(tempDir, archiveKey);

            boolean hasForgeToml      = Files.exists(tempDir.resolve("META-INF/mods.toml"));
            boolean hasNeoForgeToml   = Files.exists(tempDir.resolve("META-INF/neoforge.mods.toml"));

            if (hasForgeToml) {
                updateModsToml(tempDir, "META-INF/mods.toml");
            }
            if (hasNeoForgeToml) {
                updateModsToml(tempDir, "META-INF/neoforge.mods.toml");
            }
            boolean promotedToml = promoteToNeoForgeToml(tempDir, staleNeoForgeToml);
            TomlMixinConfigs.listInDirectory(tempDir, targetMcVersion, promotedToml,
                    nestedVersion != null ? nestedVersion : outerVersion);

            boolean changed = classesTransformed > 0 || refmapsTransformed > 0
                    || accessTransformerNormalized || strippedSynthetic || synthetics > 0 || clientStandIns > 0
                    || droppedModuleInfo
                    || hasForgeToml || hasNeoForgeToml
                    || dataMigrated > 0 || nestedPatched > 0 || relocatedMixins > 0 || relinked > 0;
            if (!changed) {
                return false;
            }

            repackageJar(tempDir, heldEntries, jijJar, null);
            LOGGER.debug("Transformed JIJ {} ({} class(es) rewritten)", jijJar.getFileName(), classesTransformed);
            return true;

        } finally {
            try (var walk = Files.walk(tempDir)) {
                walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                    try { Files.delete(p); } catch (Exception ignored) {}
                });
            }
        }
    }

    /**
     * Gives a NeoForge dedicated server's copy stand-ins for the client classes its server jar lacks,
     * so shared classes that name them still verify. Returns how many it wrote.
     */
    private int addClientStandIns(Path dir, String key) throws IOException {
        if (!com.retromod.shim.forge.ForgeDistCleaner.neoForgeDedicatedServer(com.retromod.util.McReflect.isNeoForge(),
                EnvironmentDetector.isDedicatedServer(), System.getProperties())) {
            return 0;
        }
        int written = com.retromod.shim.forge.ServerClientStandIns.embed(dir, key, targetMcVersion);
        if (written > 0) {
            strippedForServer.set(true);
            LOGGER.debug(RetromodLog.DETAIL, "Added {} stand-in(s) for client classes this server lacks", written);
        }
        return written;
    }

    /**
     * Synthesize a {@code META-INF/mods.toml} from a pre-1.13 {@code mcmod.info} (#79). 1.12.2 mods
     * predate the toml format, so modern Forge/NeoForge never scans them and the class moves and
     * ctor bridge never run. No-op unless the mod has {@code mcmod.info} and neither toml.
     * The minecraft/forge ranges are relaxed to {@code [1,)}.
     */
    void generateTomlFromMcmodInfo(Path tempDir) throws IOException {
        Path forgeToml = tempDir.resolve("META-INF/mods.toml");
        Path neoToml = tempDir.resolve("META-INF/neoforge.mods.toml");
        Path mcmod = tempDir.resolve("mcmod.info");
        if (Files.exists(forgeToml) || Files.exists(neoToml)) return;
        if (!Files.exists(mcmod)) {
            generateTomlFromLegacyModClasses(tempDir, forgeToml);
            return;
        }

        String json = JsonSecurity.readUtf8(mcmod, MAX_METADATA_SIZE,
                JsonSecurity.DEFAULT_MAX_DEPTH, "mcmod.info");

        StringBuilder body = new StringBuilder();
        java.util.List<String> ids = new java.util.ArrayList<>();

        // Emit a [[mods]] block per mcmod.info entry: a single 1.12.2 jar can declare several
        // modids (The Betweenlands ships "thebetweenlands" + "mclib"), and a first-entry-only
        // toml left the rest unregistered (#115).
        for (com.google.gson.JsonObject entry : parseMcmodEntries(json)) {
            String modId = jsonStr(entry, "modid");
            if (modId == null) modId = jsonStr(entry, "modId");
            if (modId == null || modId.isBlank()) continue;
            // Sanitize: the modId feeds the derived JPMS module name, so '-' and Java-keyword
            // segments are illegal. (adapted from Sinytra Connector (MIT))
            modId = normalizeModId(modId);
            if (ids.contains(modId)) continue; // two entries collapsing to one id -> one block

            String name = jsonStr(entry, "name");
            if (name == null || name.isBlank()) name = modId;
            appendModBlock(body, modId, jsonStr(entry, "version"), name,
                    jsonStr(entry, "description"), displayTestForMcmodEntry(entry));
            ids.add(modId);
        }

        // Fallback for an mcmod.info the JSON parser can't read (comments, odd encodings): keep the
        // pre-#115 behavior and synthesize a single-mod toml from the first regex-matched id.
        if (ids.isEmpty()) {
            String modId = firstGroup(json, "\"modid\"\\s*:\\s*\"([^\"]+)\"");
            if (modId == null) modId = firstGroup(json, "\"modId\"\\s*:\\s*\"([^\"]+)\"");
            if (modId == null || modId.isBlank()) return; // can't build a toml without the id
            String name = firstGroup(json, "\"name\"\\s*:\\s*\"([^\"]*)\"");
            modId = normalizeModId(modId);
            appendModBlock(body, modId, firstGroup(json, "\"version\"\\s*:\\s*\"([^\"]+)\""),
                    (name == null || name.isBlank()) ? modId : name,
                    firstGroup(json, "\"description\"\\s*:\\s*\"([^\"]*)\""),
                    displayTestForMcmod(json));
            ids.add(modId);
        }

        StringBuilder toml = new StringBuilder()
                .append("# Generated by Retromod from legacy mcmod.info (pre-1.13 Forge mod, #79/#115)\n")
                .append("modLoader=\"javafml\"\n")
                .append("loaderVersion=\"[1,)\"\n")
                .append("license=\"All Rights Reserved\"\n")
                .append(body);
        for (String id : ids) appendDependencyBlocks(toml, id);

        Files.createDirectories(forgeToml.getParent());
        Files.writeString(forgeToml, toml.toString());
        LOGGER.debug(RetromodLog.DETAIL, "Generated META-INF/mods.toml from legacy mcmod.info ({} mod(s): {}, #79/#115)",
                ids.size(), String.join(", ", ids));
    }

    /**
     * Whether an extracted jar is a pre-1.13 Forge mod. Forge 1.13 reused some 1.12.2 class names
     * for new classes, so a rename to the 1.12.2 stand-ins must be scoped to these jars. Every
     * 1.13+ Forge or NeoForge mod ships a mods.toml. A 1.12.2 mod ships {@code mcmod.info} or,
     * without one, still uses the 1.12 lifecycle events, a package Forge 1.13 deleted.
     */
    static boolean isPreFlatteningForgeJar(Path dir, java.util.Collection<byte[]> classes) {
        if (Files.exists(dir.resolve("META-INF/mods.toml"))
                || Files.exists(dir.resolve("META-INF/neoforge.mods.toml"))) return false;
        if (Files.exists(dir.resolve("mcmod.info"))) return true;
        for (byte[] bytes : classes) {
            if (new String(bytes, java.nio.charset.StandardCharsets.ISO_8859_1)
                    .contains("net/minecraftforge/fml/common/event/FML")) return true;
        }
        return false;
    }

    /** Marker of a 1.12.2 {@code @Mod} class the lifecycle bridge upgraded: its {@code attach} call. */
    private static final String LEGACY_ATTACH_OWNER = "com/retromod/shim/forge/embedded/LegacyForgeEvents";
    private static final int MAX_LEGACY_MOD_CLASS_SCAN = 50_000;

    /**
     * Synthesize a {@code META-INF/mods.toml} for a 1.12.2 mod that ships no {@code mcmod.info}.
     * 1.12 allowed that: FML read the id from {@code @Mod} and the mod filled its metadata in code.
     * The ids come from the {@code @Mod} classes the lifecycle bridge already upgraded, so a modern
     * mod without a toml is never given one.
     */
    private void generateTomlFromLegacyModClasses(Path tempDir, Path forgeToml) throws IOException {
        List<String> ids = new ArrayList<>();
        try (var walk = Files.walk(tempDir)) {
            Iterator<Path> it = walk.filter(f -> f.toString().endsWith(".class"))
                    .limit(MAX_LEGACY_MOD_CLASS_SCAN).iterator();
            while (it.hasNext()) {
                String id = legacyModId(Files.readAllBytes(it.next()));
                if (id != null && !ids.contains(id)) ids.add(id);
            }
        }
        if (ids.isEmpty()) return;

        StringBuilder toml = new StringBuilder()
                .append("# Generated by Retromod from the @Mod annotation (1.12.2 mod without mcmod.info)\n")
                .append("modLoader=\"javafml\"\n")
                .append("loaderVersion=\"[1,)\"\n")
                .append("license=\"All Rights Reserved\"\n");
        for (String id : ids) appendModBlock(toml, id, null, id, "", null);
        for (String id : ids) appendDependencyBlocks(toml, id);
        Files.createDirectories(forgeToml.getParent());
        Files.writeString(forgeToml, toml.toString());
        LOGGER.debug(RetromodLog.DETAIL, "Generated META-INF/mods.toml from @Mod for a 1.12.2 mod without mcmod.info ({})",
                String.join(", ", ids));
    }

    /** The value-shaped {@code @Mod} id of an upgraded 1.12.2 mod class, or null. */
    static String legacyModId(byte[] classBytes) {
        String pool = new String(classBytes, java.nio.charset.StandardCharsets.ISO_8859_1);
        if (!pool.contains(LEGACY_ATTACH_OWNER) || !pool.contains("fml/common/Mod;")) return null;
        String[] id = new String[1];
        try {
            new ClassReader(classBytes).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public AnnotationVisitor visitAnnotation(String desc, boolean visible) {
                    if (!desc.equals("Lnet/minecraftforge/fml/common/Mod;")
                            && !desc.equals("Lnet/neoforged/fml/common/Mod;")) return null;
                    return new AnnotationVisitor(Opcodes.ASM9) {
                        @Override
                        public void visit(String name, Object value) {
                            if ("value".equals(name) && value instanceof String s && !s.isBlank()) {
                                id[0] = normalizeModId(s);
                            }
                        }
                    };
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        } catch (RuntimeException malformed) {
            return null;
        }
        return id[0];
    }

    /** One {@code [[mods]]} block. Placeholder/blank versions fall back to 1.0.0; name/desc TOML-escaped. */
    private static void appendModBlock(StringBuilder sb, String modId, String version,
                                       String name, String desc, String displayTest) {
        // mcmod.info often leaves ${version}/@VERSION@ placeholders; fall back to a valid literal.
        if (version == null || version.isBlank() || version.contains("$") || version.contains("@")) {
            version = "1.0.0";
        }
        version = normalizeVersion(version);
        sb.append("\n[[mods]]\n")
          .append("modId=\"").append(modId).append("\"\n")
          .append("version=\"").append(version).append("\"\n")
          .append("displayName=\"").append(tomlEscape(name)).append("\"\n");
        // A side-only mod must tell FML to skip the other side's version handshake, or a
        // vanilla/other-side peer rejects the connection. (adapted from Sinytra Connector (MIT))
        if (displayTest != null) sb.append("displayTest=\"").append(displayTest).append("\"\n");
        sb.append("description=\"").append(tomlEscape(desc == null ? "" : desc)).append("\"\n");
    }

    /** The minecraft + forge dependency array-tables for one modid. */
    private static void appendDependencyBlocks(StringBuilder sb, String modId) {
        sb.append("\n[[dependencies.").append(modId).append("]]\n")
          .append("modId=\"minecraft\"\nmandatory=true\nversionRange=\"[1,)\"\nordering=\"NONE\"\nside=\"BOTH\"\n")
          .append("\n[[dependencies.").append(modId).append("]]\n")
          .append("modId=\"forge\"\nmandatory=true\nversionRange=\"[1,)\"\nordering=\"NONE\"\nside=\"BOTH\"\n");
    }

    /**
     * Parse mcmod.info into its mod entries: the common array form {@code [ {...}, {...} ]} or the
     * v2 wrapper {@code {"modListVersion":2,"modList":[ {...} ]}}. Returns empty (caller falls back
     * to regex) if the JSON can't be read.
     */
    private static java.util.List<com.google.gson.JsonObject> parseMcmodEntries(String json) {
        java.util.List<com.google.gson.JsonObject> out = new java.util.ArrayList<>();
        try {
            JsonSecurity.validate(json, MAX_METADATA_SIZE,
                    JsonSecurity.DEFAULT_MAX_DEPTH, "mcmod.info");
            com.google.gson.stream.JsonReader jr =
                    new com.google.gson.stream.JsonReader(new java.io.StringReader(json));
            jr.setLenient(true);
            com.google.gson.JsonElement root = com.google.gson.JsonParser.parseReader(jr);
            com.google.gson.JsonArray arr = null;
            if (root.isJsonArray()) {
                arr = root.getAsJsonArray();
            } else if (root.isJsonObject()) {
                com.google.gson.JsonObject obj = root.getAsJsonObject();
                if (obj.has("modList") && obj.get("modList").isJsonArray()) {
                    arr = obj.getAsJsonArray("modList"); // mcmod.info v2 wrapper
                } else {
                    out.add(obj); // a bare single object
                    return out;
                }
            }
            if (arr != null) {
                for (com.google.gson.JsonElement el : arr) {
                    if (el.isJsonObject()) out.add(el.getAsJsonObject());
                }
            }
        } catch (Throwable parseFail) {
            // Leave empty: caller uses the regex fallback. Throwable, not Exception, so a hostile
            // mcmod.info that StackOverflowErrors inside gson degrades instead of aborting the jar.
        }
        return out;
    }

    private static String jsonStr(com.google.gson.JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : null;
    }

    private static String displayTestForMcmodEntry(com.google.gson.JsonObject e) {
        if (jsonBool(e, "clientSideOnly")) return IGNORE_ALL;
        if (jsonBool(e, "serverSideOnly")) return IGNORE_SERVER;
        return null;
    }

    private static boolean jsonBool(com.google.gson.JsonObject o, String key) {
        try {
            return o.has(key) && o.get(key).isJsonPrimitive() && o.get(key).getAsBoolean();
        } catch (Exception e) {
            return false;
        }
    }

    private static String firstGroup(String s, String regex) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(regex).matcher(s);
        return m.find() ? m.group(1) : null;
    }

    /** Make a string safe inside a double-quoted TOML value (no quotes/backslashes/newlines). */
    private static String tomlEscape(String s) {
        return s.replace("\\", " ").replace("\"", "'").replace("\n", " ").replace("\r", " ").trim();
    }

    /**
     * Java reserved words. A JPMS module-name segment equal to one of these is illegal,
     * so a synthesized modid that lands on one gets a suffix. (adapted from Sinytra Connector (MIT))
     */
    private static final Set<String> JAVA_RESERVED = Set.of(
        "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char",
        "class", "const", "continue", "default", "do", "double", "else", "enum",
        "extends", "final", "finally", "float", "for", "goto", "if", "implements",
        "import", "instanceof", "int", "interface", "long", "native", "new", "package",
        "private", "protected", "public", "return", "short", "static", "strictfp",
        "super", "switch", "synchronized", "this", "throw", "throws", "transient",
        "try", "void", "volatile", "while", "true", "false", "null", "_"
    );

    /**
     * Normalize a synthesized modid so the derived JPMS module name is valid: FML forbids
     * '-' (and other non [a-z0-9_] chars) in a modid, and a segment equal to a Java keyword
     * breaks module resolution. Lowercase, map illegal chars to '_', and if the result is a
     * reserved word (or would start with a digit) append '_'. (adapted from Sinytra Connector (MIT))
     */
    static String normalizeModId(String modId) {
        String id = modId.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_");
        if (id.isEmpty() || Character.isDigit(id.charAt(0))) {
            id = "_" + id;
        }
        if (JAVA_RESERVED.contains(id)) {
            id = id + "_";
        }
        return id;
    }

    /**
     * Normalize a synthesized mod version for FML/JPMS: '+' (build metadata) is illegal in a
     * module version, and a module version that does not start with a digit is rejected, so fall
     * back to a valid literal in that case. (adapted from Sinytra Connector (MIT))
     */
    static String normalizeVersion(String version) {
        String v = version.replace('+', '_');
        // mcmod.info is untrusted and the JSON path decodes escapes into real quotes/newlines,
        // so a crafted version could break out of the quoted TOML value and inject keys. Allow
        // only a digit-led [A-Za-z0-9._-] version (also a valid JPMS module version); anything
        // else falls back to the literal.
        if (v.isEmpty() || !Character.isDigit(v.charAt(0)) || !v.matches("[A-Za-z0-9._-]+")) {
            return "1.0.0";
        }
        return v;
    }

    /** FML displayTest value that suppresses the peer's version check for a client-only mod. */
    private static final String IGNORE_ALL = "IGNORE_ALL_VERSION";
    /** FML displayTest value that suppresses the server's version check for a server-only mod. */
    private static final String IGNORE_SERVER = "IGNORE_SERVER_VERSION";

    /**
     * The FML {@code displayTest} value for a side, or {@code null} for BOTH/UNKNOWN (leave the
     * default handshake in place). A client-only mod ignores the whole version check so a vanilla
     * server accepts the client; a server-only mod ignores the server's side of the check.
     * (adapted from Sinytra Connector (MIT))
     */
    static String displayTestForEnvironment(ModEnvironmentDetector.ModEnvironment env) {
        return switch (env) {
            case CLIENT -> IGNORE_ALL;
            case SERVER -> IGNORE_SERVER;
            default -> null;
        };
    }

    /** Read mcmod.info's clientSideOnly/serverSideOnly booleans and map to a displayTest value. */
    private static String displayTestForMcmod(String mcmodJson) {
        if (Pattern.compile("\"clientSideOnly\"\\s*:\\s*true", Pattern.CASE_INSENSITIVE)
                .matcher(mcmodJson).find()) {
            return IGNORE_ALL;
        }
        if (Pattern.compile("\"serverSideOnly\"\\s*:\\s*true", Pattern.CASE_INSENSITIVE)
                .matcher(mcmodJson).find()) {
            return IGNORE_SERVER;
        }
        return null;
    }

    /** Update mods.toml / neoforge.mods.toml to target the correct MC version. */
    private void updateModsToml(Path dir, String tomlPath) throws IOException {
        Path tomlFile = dir.resolve(tomlPath);
        if (!Files.exists(tomlFile)) return;

        String content = Files.readString(tomlFile);
        String original = content;

        content = updateMinecraftVersionRange(content);

        // The language provider checks loaderVersion against its own version, which moves with
        // every Forge release (javafml 66 on 26.3). A bounded range such as [47,48) rejects the
        // mod at discovery, before any bytecode runs, on Forge as well as NeoForge.
        content = relaxLoaderVersion(content);

        // Forge 1.16+ rejects a jar whose mods.toml lacks a top-level license;
        // supply a neutral default when the source has none (#62).
        content = ensureLicense(content);

        // A side-only mod needs displayTest so the other side does not reject the connection.
        content = ensureDisplayTest(content);

        if (!content.contains("retromod_transformed")) {
            content = content + "\n# Transformed by Retromod (original version modified)\n";
        }

        if (!content.equals(original)) {
            Files.writeString(tomlFile, content);
            LOGGER.debug(RetromodLog.DETAIL, "Updated {}: minecraft versionRange -> [{}]", tomlPath, targetMcVersion);
        }
    }

    /**
     * On a NeoForge 1.20.2+ host, promote a legacy {@code META-INF/mods.toml} to
     * {@code META-INF/neoforge.mods.toml}. NeoForge renamed the file in 1.20.2 and
     * skips a jar carrying only {@code mods.toml} at scan time, before any bytecode
     * runs, so a 1.20.1 (Neo)Forge mod never loads (#42). Gated to NeoForge.
     * {@code staleNeoForgeToml} is {@link ForgeTomlChoice#hasStaleNeoForgeToml}, read from the
     * original classes before the class pass. Returns whether it promoted the file.
     */
    private boolean promoteToNeoForgeToml(Path tempDir, boolean staleNeoForgeToml) throws IOException {
        if (!com.retromod.util.McReflect.isNeoForge()) return false;
        // 1.20.1 still wants mods.toml
        if (RetromodVersion.mcVersionExceeds("1.20.2", targetMcVersion)) return false;

        Path forgeToml = tempDir.resolve("META-INF/mods.toml");
        Path neoToml = tempDir.resolve("META-INF/neoforge.mods.toml");
        // A leftover neoforge.mods.toml beside the Forge metadata is replaced by the real one.
        if (!Files.exists(forgeToml) || (Files.exists(neoToml) && !staleNeoForgeToml)) return false;

        String content = promoteTomlContentForNeoForge(Files.readString(forgeToml));
        Files.writeString(neoToml, content);
        Files.delete(forgeToml); // NeoForge keys off the filename
        LOGGER.debug(RetromodLog.DETAIL, "Promoted META-INF/mods.toml -> neoforge.mods.toml for NeoForge {} (#42)",
                targetMcVersion);
        return true;
    }

    /**
     * Apply the mods.toml -> neoforge.mods.toml content transforms (relax the top-level
     * loaderVersion, repoint the mandatory {@code forge} loader dependency at {@code neoforge})
     * without touching the filesystem. Shared by the runtime {@link #promoteToNeoForgeToml} and the
     * offline CLI promotion path, which renames the entry itself.
     */
    public static String promoteTomlContentForNeoForge(String toml) {
        return pointForgeDependencyAtNeoForge(relaxLoaderVersion(toml));
    }

    /**
     * Strip the Mixin synthetic-args dummy package from the extracted mod (#87).
     * Some 1.20.1-era Forge mods ship a placeholder at
     * {@code org/spongepowered/asm/synthetic/args/Dummy.class}. NeoForge 1.20.2+ has
     * its own {@code mixin_synthetic} module owning that package, so a jar still
     * shipping the dummy split-packages with it and module resolution fails at boot.
     * Old Forge hosts still need the dummy.
     */
    private void stripMixinSyntheticPackage(Path tempDir) throws IOException {
        if (!stripsMixinSyntheticPackage(targetMcVersion)) return;

        if (stripMixinSyntheticEntries(tempDir)) {
            LOGGER.debug(RetromodLog.DETAIL, "Stripped org/spongepowered/asm/synthetic/ from mod jar - NeoForge's "
                    + "mixin_synthetic module owns that package (#87)");
        }
    }

    private static final String MIXIN_SYNTHETIC_PACKAGE = "org/spongepowered/asm/synthetic/";

    /** Whether the target is a NeoForge host from 1.20.2 on, whose own module owns Mixin's synthetic package. */
    static boolean stripsMixinSyntheticPackage(String targetMcVersion) {
        return com.retromod.util.McReflect.isNeoForge()
                && !RetromodVersion.mcVersionExceeds("1.20.2", targetMcVersion);
    }

    /** Whether a jar writer leaves out this entry: it is in Mixin's synthetic package on such a host (#87). */
    public static boolean dropsMixinSyntheticEntry(String entryName, String targetMcVersion) {
        return entryName.startsWith(MIXIN_SYNTHETIC_PACKAGE) && stripsMixinSyntheticPackage(targetMcVersion);
    }

    /**
     * Drop a bundled Forge build of MixinExtras when NeoForge provides its own (#308).
     * NeoForge never reads a Forge mod's jar-in-jar, so the copy was inert. Once the mod is
     * promoted, NeoForge loads it beside its own MixinExtras, both export the same packages, and
     * module resolution fails before any mod runs.
     */
    private void stripBundledMixinExtras(Path tempDir) throws IOException {
        if (!com.retromod.util.McReflect.isNeoForge()) return;
        if (RetromodVersion.mcVersionExceeds("1.20.2", targetMcVersion)) return;
        if (!com.retromod.util.McReflect.classExists("com.llamalad7.mixinextras.MixinExtrasBootstrap")) {
            return;
        }

        int removed = stripJarInJarArtifact(tempDir, "io.github.llamalad7", "mixinextras-forge");
        if (removed > 0) {
            LOGGER.debug(RetromodLog.DETAIL, "Removed the bundled Forge MixinExtras; NeoForge provides its own (#308)");
        }
    }

    /**
     * Remove one artifact from {@code META-INF/jarjar/metadata.json} and delete the jar its entry
     * names. The path can point outside {@code META-INF/jarjar/}, for example into
     * {@code META-INF/jars/}. Returns how many entries were removed.
     */
    static int stripJarInJarArtifact(Path dir, String group, String artifact) throws IOException {
        Path metadata = dir.resolve("META-INF/jarjar/metadata.json");
        if (!Files.isRegularFile(metadata)) return 0;

        String json = Files.readString(metadata);
        JsonSecurity.validate(json, "jar-in-jar metadata");
        com.google.gson.JsonObject root = com.google.gson.JsonParser.parseString(json).getAsJsonObject();
        if (!root.has("jars") || !root.get("jars").isJsonArray()) return 0;

        com.google.gson.JsonArray kept = new com.google.gson.JsonArray();
        int removed = 0;
        Path base = dir.toAbsolutePath().normalize();
        for (com.google.gson.JsonElement element : root.getAsJsonArray("jars")) {
            if (!isJarInJarArtifact(element, group, artifact)) {
                kept.add(element);
                continue;
            }
            com.google.gson.JsonElement path = element.getAsJsonObject().get("path");
            if (path != null && path.isJsonPrimitive()) {
                Path jar = base.resolve(path.getAsString()).normalize();
                if (jar.startsWith(base)) Files.deleteIfExists(jar);
            }
            removed++;
        }
        if (removed == 0) return 0;

        root.add("jars", kept);
        Files.writeString(metadata,
                new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(root));
        return removed;
    }

    private static boolean isJarInJarArtifact(com.google.gson.JsonElement element,
            String group, String artifact) {
        if (!element.isJsonObject()) return false;
        com.google.gson.JsonElement id = element.getAsJsonObject().get("identifier");
        if (id == null || !id.isJsonObject()) return false;
        com.google.gson.JsonObject identifier = id.getAsJsonObject();
        return identifier.has("group") && group.equals(identifier.get("group").getAsString())
                && identifier.has("artifact") && artifact.equals(identifier.get("artifact").getAsString());
    }

    /**
     * Delete {@code org/spongepowered/asm/synthetic/} and prune now-empty ancestors.
     * A mod shading full Mixin keeps its other {@code org/spongepowered/asm/} content.
     */
    static boolean stripMixinSyntheticEntries(Path tempDir) throws IOException {
        Path synthetic = tempDir.resolve("org/spongepowered/asm/synthetic");
        if (!Files.exists(synthetic)) return false;

        try (var walk = Files.walk(synthetic)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try { Files.delete(p); } catch (IOException ignored) {}
            });
        }

        // prune now-empty ancestors
        Path parent = synthetic.getParent();
        while (parent != null && !parent.equals(tempDir)) {
            try (var children = Files.list(parent)) {
                if (children.findAny().isPresent()) break;
            }
            Files.delete(parent);
            parent = parent.getParent();
        }
        return true;
    }

    /**
     * Relax the top-level {@code loaderVersion} to {@code "[1,)"}. A Forge/old-NeoForge
     * value is checked against the host's FancyModLoader version, which doesn't track
     * that number, so a literal range rejects the mod on NeoForge.
     */
    public static String relaxLoaderVersion(String toml) {
        return toml.replaceAll("(?m)^(\\s*loaderVersion\\s*=\\s*)(\"[^\"]*\"|'[^']*')", "$1\"[1,)\"");
    }

    private static final Pattern VERSION_RANGE_VALUE =
            Pattern.compile("(versionRange\\s*=\\s*\")([^\"]*)\"");
    private static final Pattern SPACED_DEPENDENCY_HEADER = Pattern.compile("\\[\\[[ \\t]+dependencies\\.");
    // One bracketed interval of a range: [1.21], [1.21,1.21.1), (,1.20] or [1.21,).
    private static final Pattern RANGE_INTERVAL =
            Pattern.compile("([\\[(])\\s*([^,\\[\\]()]*?)\\s*(?:,\\s*([^,\\[\\]()]*?)\\s*)?([\\])])");

    /**
     * A Maven version range opened above from its lowest version, or {@code spec} unchanged when it
     * already accepts every newer version or cannot be read.
     */
    static String openFromLowest(String spec) {
        String text = spec.trim();
        if (text.isEmpty() || text.equals("*")) return spec;
        // A bare version such as 1.21.8 means at least that version.
        if (Character.isDigit(text.charAt(0)) && text.matches("[^\\[\\](),\\s]+")) return "[" + text + ",)";

        Matcher interval = RANGE_INTERVAL.matcher(text);
        String lowest = null;
        String lowestBracket = "[";
        boolean unbounded = false;
        int end = 0;
        while (interval.find()) {
            // Only commas may sit between intervals, or this is not a range this method understands.
            if (!text.substring(end, interval.start()).matches("\\s*,?\\s*")) return spec;
            end = interval.end();
            boolean single = interval.group(3) == null;
            String lower = interval.group(2);
            if (!single && interval.group(3).isEmpty()) return spec;
            if (lower.isEmpty()) {
                unbounded = true;
            } else if (lowest == null || RetromodVersion.compareMcVersions(lower, lowest) < 0) {
                lowest = lower;
                lowestBracket = single ? "[" : interval.group(1);
            }
        }
        // A trailing comma, as Better Clouds writes after its NeoForge ranges, ends the set.
        if (end == 0 || !text.substring(end).matches("\\s*,?\\s*")) return spec;
        // An interval with no lower bound already reaches the oldest version.
        if (unbounded || lowest == null) return "[0,)";
        return lowestBracket + lowest + ",)";
    }

    /** The offline paths' toml relaxation: open ranges, optional siblings, and loaderVersion [1,). */
    public static String relaxDependencies(String toml) {
        StringBuilder result = new StringBuilder();
        String[] blocks = toml.split("(?=\\[\\[dependencies\\.)");

        for (String block : blocks) {
            // The preamble and other tables pass through.
            if (!block.contains("modId")) {
                result.append(block);
                continue;
            }
            // A preamble holding inline arrays is no single block; the inline pass below relaxes each entry instead.
            if (!block.startsWith("[[dependencies.") && !ModsTomlEntries.inlineDependencies(block).isEmpty()) {
                // The split above misses a spaced [[ dependencies.x ]] header, so from there on the block is relaxed as before.
                Matcher spaced = SPACED_DEPENDENCY_HEADER.matcher(block);
                if (!spaced.find()) {
                    result.append(block);
                    continue;
                }
                result.append(block, 0, spaced.start());
                block = block.substring(spaced.start());
            }

            boolean isMinecraft = block.contains("\"minecraft\"");
            boolean isNeoForge = block.contains("\"neoforge\"");
            boolean isForge = block.contains("\"forge\"");
            boolean isCoreDependent = isMinecraft || isNeoForge || isForge;
            // An incompatible or discouraged dependency's range lists versions to avoid.
            if (block.matches("(?s).*\\btype\\s*=\\s*[\"'](?i:incompatible|discouraged)[\"'].*")) {
                result.append(block);
                continue;
            }

            // Every range shape opens from its lowest version: [1.21,1.21.1), the exact [1.21.1]
            // that rejected every newer host (#188, Caelum), a bare 1.21.8, and a set of ranges
            // such as Distant Horizons' [1.21],[1.21.1].
            Matcher range = VERSION_RANGE_VALUE.matcher(block);
            StringBuilder opened = new StringBuilder();
            while (range.find()) {
                range.appendReplacement(opened, Matcher.quoteReplacement(
                        range.group(1) + openFromLowest(range.group(2)) + "\""));
            }
            range.appendTail(opened);
            block = opened.toString();

            if (!isCoreDependent) {
                // Matches the in-game path: an optional dependency is still range-checked
                // when present, and a sibling built for the host rarely fits the old range.
                block = block.replaceAll(
                    "(versionRange\\s*=\\s*\")[^\"]*\"",
                    "$1[0,)\""
                );
                block = block.replaceAll(
                    "(type\\s*=\\s*\")required\"",
                    "$1optional\""
                );
                // old mandatory=true format
                block = block.replaceAll(
                    "(mandatory\\s*=\\s*)true",
                    "$1false"
                );
                // NeoForge from 1.20.2 ignores mandatory and treats a block without a type
                // as required, so an optional old-format dependency must say so.
                if (block.matches("(?s).*\\bmandatory\\s*=.*")
                        && !block.matches("(?s).*\\btype\\s*=.*")) {
                    block = block.replaceFirst("(?m)^(\\s*mandatory\\s*=[^\\n]*)$",
                            "$1\ntype=\"optional\"");
                }
            }

            result.append(block);
        }

        // The inline form gets the same rules: core ranges open from their lowest version, libraries become optional.
        String relaxed = relaxInlineDependencies(result.toString(),
                (modId, range) -> isCoreDependency(modId) ? openFromLowest(range) : "[0,)");

        // The language provider checks loaderVersion against its own version, which moves
        // with every Forge release, so a bounded range rejects the mod at discovery.
        return relaxLoaderVersion(relaxed);
    }

    /** Minecraft and the two loaders, which stay required when the other dependencies become optional. */
    private static boolean isCoreDependency(String modId) {
        return "minecraft".equals(modId) || "neoforge".equals(modId) || "forge".equals(modId);
    }

    /** Relaxes each inline dependency entry as the table rules do, with {@code range} mapping a modId and old range to the new range. */
    static String relaxInlineDependencies(String toml, BinaryOperator<String> range) {
        List<ModsTomlEntries.Edit> edits = new ArrayList<>();
        // Only the changed values are rewritten, in the quotes the file uses, so the rest of each line stays.
        for (ModsTomlEntries.Entry entry : ModsTomlEntries.inlineDependencies(toml)) {
            String modId = entry.get("modId");
            String type = entry.get("type");
            // An incompatible or discouraged dependency's range lists the versions to avoid.
            if (modId == null || type != null && NEGATIVE_TYPE.matcher(type.trim()).matches()) continue;
            ModsTomlEntries.Value versionRange = entry.values().get("versionRange");
            if (versionRange != null) {
                edits.add(replacing(versionRange, range.apply(modId.trim(), versionRange.text())));
            }
            if (isCoreDependency(modId.trim())) continue;
            // A sibling library becomes optional in whichever keys the entry uses.
            ModsTomlEntries.Value typeValue = entry.values().get("type");
            if (typeValue != null && typeValue.text().trim().equalsIgnoreCase("required")) {
                edits.add(replacing(typeValue, "optional"));
            }
            ModsTomlEntries.Value mandatory = entry.values().get("mandatory");
            if (mandatory != null && mandatory.text().trim().equalsIgnoreCase("true")) {
                edits.add(replacing(mandatory, "false"));
            }
            // NeoForge from 1.20.2 ignores mandatory and treats an entry without a type as required.
            if (mandatory != null && typeValue == null) {
                char quote = entry.quote();
                int at = entry.afterLastValue();
                edits.add(new ModsTomlEntries.Edit(at, at, ", type = " + quote + "optional" + quote));
            }
        }
        return ModsTomlEntries.apply(toml, edits);
    }

    private static final Pattern NEGATIVE_TYPE = Pattern.compile("(?i)incompatible|discouraged");

    private static ModsTomlEntries.Edit replacing(ModsTomlEntries.Value value, String text) {
        return new ModsTomlEntries.Edit(value.start(), value.end(), value.quoted(text));
    }

    /**
     * Ensure the toml declares a top-level {@code license}; Forge 1.16+ rejects a mod
     * whose {@code mods.toml} lacks one (#62). Inserted before the first table header,
     * since TOML top-level keys must precede any {@code [table]}.
     */
    static String ensureLicense(String toml) {
        if (java.util.regex.Pattern.compile("(?m)^\\s*license\\s*=").matcher(toml).find()) {
            return toml; // author already declares one
        }
        String line = "license=\"All Rights Reserved\" # added by Retromod (source declared none) (#62)\n";
        java.util.regex.Matcher firstTable =
                java.util.regex.Pattern.compile("(?m)^\\s*\\[").matcher(toml);
        if (firstTable.find()) {
            return toml.substring(0, firstTable.start()) + line + toml.substring(firstTable.start());
        }
        return toml.endsWith("\n") ? toml + line : toml + "\n" + line;
    }

    /**
     * Ensure a side-only mod declares a {@code displayTest} in its {@code [[mods]]} block, so
     * FML skips the other side's version handshake and a vanilla/other-side peer accepts the
     * connection. No-op for BOTH/UNKNOWN mods or when the author already set displayTest.
     *
     * <p>Side is read only from an author-provided {@code side=} inside the mod's own
     * {@code [[mods]]} block, never from a whole-file scan: elsewhere in an FML toml,
     * {@code side=} lives in {@code [[dependencies.<modid>]]} blocks and describes the
     * DEPENDENCY's side, so a whole-file scan misreads a both-sided mod with a side-scoped
     * dependency as single-sided. The mcmod.info path (clientSideOnly/serverSideOnly) stays
     * the authoritative side source. (adapted from Sinytra Connector (MIT))
     */
    static String ensureDisplayTest(String toml) {
        if (Pattern.compile("(?m)^\\s*displayTest\\s*=").matcher(toml).find()) {
            return toml; // author already declares one
        }
        String value = displayTestForEnvironment(sideFromModsBlock(toml));
        if (value == null) return toml; // BOTH / UNKNOWN / no explicit mod-level side

        Matcher modsHeader = Pattern.compile("(?m)^\\s*\\[\\[mods\\]\\]\\s*$").matcher(toml);
        if (!modsHeader.find()) return toml; // no [[mods]] table to attach it to

        int insertAt = toml.indexOf('\n', modsHeader.end());
        if (insertAt < 0) return toml;
        String line = "\ndisplayTest=\"" + value + "\" # added by Retromod (side-only mod)";
        return toml.substring(0, insertAt) + line + toml.substring(insertAt);
    }

    /**
     * Read an explicit {@code side=} only from the mod's own {@code [[mods]]} block (bounded by
     * the next table header), never from a {@code [[dependencies.*]]} block. Returns
     * {@code UNKNOWN} when no {@code [[mods]]} block exists or it declares no {@code side}.
     */
    static ModEnvironmentDetector.ModEnvironment sideFromModsBlock(String toml) {
        Matcher modsHeader = Pattern.compile("(?m)^\\s*\\[\\[mods\\]\\]\\s*$").matcher(toml);
        if (!modsHeader.find()) return ModEnvironmentDetector.ModEnvironment.UNKNOWN;

        int blockStart = modsHeader.end();
        // The [[mods]] block ends at the next table header ([ ... ) on its own line.
        Matcher nextTable = Pattern.compile("(?m)^\\s*\\[").matcher(toml);
        int blockEnd = toml.length();
        if (nextTable.find(blockStart)) {
            blockEnd = nextTable.start();
        }
        String modsBlock = toml.substring(blockStart, blockEnd);
        return ModEnvironmentDetector.parseSide(modsBlock);
    }

    /**
     * Repoint a mod's mandatory {@code forge} loader dependency at {@code neoforge} and discard
     * its Forge loader-version floor. NeoForge has no mod with id {@code forge}, and its version
     * does not track Forge's 47.x numbering, so carrying a range such as {@code [47,)} across the
     * rename still rejects NeoForge 26.1 before any mod code runs (#42, #207).
     */
    static String pointForgeDependencyAtNeoForge(String toml) {
        // The inline form names the loader inside an array, such as dependencies.x = [{modId = 'forge', ...}].
        List<ModsTomlEntries.Edit> edits = new ArrayList<>();
        for (ModsTomlEntries.Entry entry : ModsTomlEntries.inlineDependencies(toml)) {
            if (!"forge".equals(entry.get("modId"))) continue;
            edits.add(replacing(entry.values().get("modId"), "neoforge"));
            ModsTomlEntries.Value versionRange = entry.values().get("versionRange");
            if (versionRange != null) edits.add(replacing(versionRange, "[0,)"));
        }
        String repointed = ModsTomlEntries.apply(toml, edits);
        StringBuilder result = new StringBuilder(repointed.length());
        String[] blocks = repointed.split("(?m)(?=^\\s*\\[\\[dependencies\\.)", -1);
        for (String block : blocks) {
            Matcher modId = MOD_ID_PATTERN.matcher(block);
            if (modId.find() && "forge".equals(modId.group(1))) {
                block = block.replaceFirst(
                        "(modId\\s*=\\s*)\"forge\"", "$1\"neoforge\"");
                block = block.replaceFirst(
                        "(?m)^(\\s*versionRange\\s*=\\s*)(\"[^\"]*\"|'[^']*')",
                        "$1\"[0,)\"");
            }
            result.append(block);
        }
        return result.toString();
    }

    private static final Pattern NEGATIVE_DEPENDENCY_TYPE = Pattern.compile(
            "^\\s*type\\s*=\\s*[\"'](incompatible|discouraged)[\"']", Pattern.CASE_INSENSITIVE);

    private static final Pattern DEPENDENCY_TYPE = Pattern.compile("^\\s*type\\s*=");

    /** Marks every line of a dependency block that declares a {@code type}. */
    static boolean[] typedDependencyLines(String[] lines) {
        return blockLinesMatching(lines, DEPENDENCY_TYPE);
    }

    /**
     * Marks every line of a dependency block whose {@code type} is {@code incompatible} or
     * {@code discouraged}. The type may come before or after the {@code versionRange}.
     */
    static boolean[] negativeDependencyLines(String[] lines) {
        return blockLinesMatching(lines, NEGATIVE_DEPENDENCY_TYPE);
    }

    /** Marks every line of each dependency block in which some line matches {@code pattern}. */
    private static boolean[] blockLinesMatching(String[] lines, Pattern pattern) {
        boolean[] marked = new boolean[lines.length];
        int blockStart = -1;
        for (int i = 0; i <= lines.length; i++) {
            boolean header = i < lines.length && lines[i].trim().startsWith("[");
            if (header || i == lines.length) {
                if (blockStart >= 0) {
                    boolean matches = false;
                    for (int j = blockStart; j < i; j++) {
                        if (pattern.matcher(lines[j]).find()) matches = true;
                    }
                    if (matches) java.util.Arrays.fill(marked, blockStart, i, true);
                }
                blockStart = i < lines.length && lines[i].trim().startsWith("[[dependencies")
                        ? i : -1;
            }
        }
        return marked;
    }

    /** The modId of the dependency block each line belongs to, or null outside such a block. */
    static String[] dependencyModIds(String[] lines) {
        String[] modIds = new String[lines.length];
        int blockStart = -1;
        for (int i = 0; i <= lines.length; i++) {
            boolean header = i < lines.length && lines[i].trim().startsWith("[");
            if (header || i == lines.length) {
                if (blockStart >= 0) {
                    java.util.Arrays.fill(modIds, blockStart, i, blockModId(lines, blockStart, i));
                }
                blockStart = i < lines.length && lines[i].trim().startsWith("[[dependencies")
                        ? i : -1;
            }
        }
        return modIds;
    }

    private static String blockModId(String[] lines, int start, int end) {
        for (int j = start; j < end; j++) {
            // lookingAt keeps a trailing inline comment working, but a commented-out #modId never
            // counts: some mods leave a whole #[[dependencies]] block inside the one above it.
            Matcher modId = MOD_ID_PATTERN.matcher(lines[j].trim());
            if (modId.lookingAt()) return modId.group(1);
        }
        return null;
    }

    /**
     * Update the minecraft versionRange in TOML content, and relax ranges for
     * third-party APIs Retromod shims (otherwise the loader blocks the mod even
     * though its bytecode is already transformed).
     */
    private String updateMinecraftVersionRange(String toml) {
        StringBuilder result = new StringBuilder();
        String[] lines = toml.split("\n");
        boolean[] negativeRange = negativeDependencyLines(lines);
        boolean[] typed = typedDependencyLines(lines);
        // TOML keys have no order, so each line takes its block's modId, even one written last.
        String[] blockModIds = dependencyModIds(lines);

        for (int lineIndex = 0; lineIndex < lines.length; lineIndex++) {
            String line = lines[lineIndex];
            String trimmed = line.trim();

            // An incompatible or discouraged dependency's range lists the versions to avoid, so
            // widening it would reject every version instead of none.
            if (negativeRange[lineIndex]) {
                result.append(line).append("\n");
                continue;
            }

            String currentDepModId = blockModIds[lineIndex];
            if (currentDepModId != null && trimmed.startsWith("versionRange")) {
                if ("minecraft".equals(currentDepModId)) {
                    result.append("versionRange = \"[").append(targetMcVersion).append(",)\"\n");
                    LOGGER.debug(RetromodLog.DETAIL, "  Updated minecraft versionRange -> [{},...)", targetMcVersion);
                } else if (SHIMMED_API_MOD_IDS.contains(currentDepModId)) {
                    result.append("versionRange = \"[0,)\"\n");
                    LOGGER.debug(RetromodLog.DETAIL, "  Relaxed API dependency: {} -> [0,...) (Retromod has shims)", currentDepModId);
                } else if ("forge".equals(currentDepModId) || "neoforge".equals(currentDepModId)) {
                    result.append("versionRange = \"[0,)\"\n");
                } else {
                    // A sibling mod built for the host rarely satisfies a range written for the
                    // old version: Farmer's Delight 1.3.4 sorts below "1.20.1-1.2.4" (#273). An
                    // optional dependency is still range-checked when present, so the range goes.
                    result.append("versionRange = \"[0,)\"\n");
                    LOGGER.debug(RetromodLog.DETAIL, "  Relaxed dependency: {} -> [0,...)", currentDepModId);
                }
            } else if (currentDepModId != null &&
                       !("minecraft".equals(currentDepModId) || "neoforge".equals(currentDepModId) || "forge".equals(currentDepModId))
                       && trimmed.startsWith("mandatory")) {
                result.append("mandatory = false\n");
                // NeoForge from 1.20.2 ignores mandatory and treats a block without a type as
                // required, so GeckoLib's optional geckoanimfix became a hard failure.
                if (!typed[lineIndex]) result.append("type = \"optional\"\n");
            } else if (currentDepModId != null &&
                       !("minecraft".equals(currentDepModId) || "neoforge".equals(currentDepModId) || "forge".equals(currentDepModId))
                       && trimmed.matches("type\\s*=\\s*\"required\".*")) {
                // NeoForge format: type="required" -> "optional"
                result.append(line.replaceFirst("\"required\"", "\"optional\"")).append("\n");
            } else {
                result.append(line).append("\n");
            }
        }

        // The inline form gets the same rules: Minecraft opens from the host, other ranges go, libraries become optional.
        return relaxInlineDependencies(result.toString(),
                (modId, range) -> "minecraft".equals(modId) ? "[" + targetMcVersion + ",)" : "[0,)");
    }

    /**
     * Inject a no-op {@code extractContents} into Button/AbstractButton subclasses.
     * MC 26.1's AbstractButton gained that abstract method; old widgets that don't
     * implement it hit AbstractMethodError.
     */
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

            // no-op body; can't call super since it's abstract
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

    /** Make every mixin config under {@code dir} non-fatal. */
    private void makeMixinConfigsNonFatal(Path dir) {
        try (var stream = Files.walk(dir)) {
            for (Path file : stream.filter(Files::isRegularFile).toList()) {
                String entryName = dir.relativize(file).toString()
                    .replace(File.separator, "/");
                if (isMixinConfigFile(entryName)) {
                    try {
                        String json = readJsonFile(file, "Mixin config JSON");
                        String transformed = makeMixinConfigNonFatal(json);
                        if (!transformed.equals(json)) {
                            Files.writeString(file, transformed, java.nio.charset.StandardCharsets.UTF_8);
                        }
                    } catch (Exception e) {
                        LOGGER.warn("Failed to process mixin config {}: {}", entryName, e.getMessage());
                    }
                }
            }
        } catch (IOException e) {
            LOGGER.warn("Failed to scan for mixin configs: {}", e.getMessage());
        }
    }

    /**
     * Set {@code "required": false} and {@code "injectors": {"defaultRequire": 0}}
     * so @Accessor/@Invoker targeting fields/methods removed in newer MC don't crash.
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

    private boolean isMixinConfigFile(String path) {
        String name = path.contains("/") ? path.substring(path.lastIndexOf('/') + 1) : path;
        if (name.endsWith(".mixins.json")) return true;       // modid.mixins.json
        if (name.endsWith("mixin.json")) return true;         // modid.mixin.json
        if (name.startsWith("mixins.") && name.endsWith(".json")) return true; // mixins.modid.json
        if (path.contains("mixins/") && name.endsWith(".json") && name.contains("mixin")) return true;
        return false;
    }

    /**
     * Convert Fabric access wideners / class tweakers in a Forge/NeoForge jar
     * (cross-loader mods ship both) into an AccessTransformer at
     * {@code META-INF/accesstransformer.cfg}, then remove the AW file (Forge
     * can't read that format).
     *
     * <p>Skipped when the jar already declares an AT at that path, so an
     * author-provided AT is never clobbered. The converter refuses an
     * intermediary-namespace AW (no name remapping happens here), which is then
     * simply deleted rather than turned into an unresolvable AT.
     */
    private void stripAccessWideners(Path dir) {
        Path atFile = dir.resolve("META-INF").resolve("accesstransformer.cfg");
        boolean containsAT = Files.exists(atFile);
        StringBuilder generatedAt = new StringBuilder();

        try (var stream = Files.walk(dir)) {
            for (Path file : stream.filter(Files::isRegularFile).toList()) {
                String name = file.getFileName().toString();
                String nameLower = name.toLowerCase(java.util.Locale.ROOT);
                if (nameLower.endsWith(".accesswidener") || nameLower.endsWith(".classtweaker")) {
                    if (!containsAT) {
                        try {
                            String at = AccessWidenerToAtConverter.convert(Files.readString(file));
                            if (!at.isBlank()) {
                                generatedAt.append(at);
                            }
                        } catch (Exception e) {
                            LOGGER.debug("Could not convert access widener {}: {}", name, e.getMessage());
                        }
                    }
                    LOGGER.debug(RetromodLog.DETAIL, "Removing Fabric access widener from Forge mod: {}", name);
                    Files.delete(file);
                }
            }
        } catch (IOException e) {
            LOGGER.debug("Failed to scan for access wideners: {}", e.getMessage());
        }

        if (generatedAt.length() > 0) {
            try {
                Files.createDirectories(atFile.getParent());
                Files.writeString(atFile, generatedAt.toString());
                LOGGER.debug(RetromodLog.DETAIL, "Emitted META-INF/accesstransformer.cfg from Fabric access widener(s)");
            } catch (IOException e) {
                LOGGER.warn("Failed to write generated accesstransformer.cfg: {}", e.getMessage());
            }
        }
    }

    /**
     * Normalize legacy AccessTransformer syntax that current NeoForge rejects.
     * Some older Forge mods wrote a class target like a JVM object descriptor,
     * with a trailing semicolon. Old Forge accepted it, but the current parser
     * treats the semicolon as part of the binary class name and aborts discovery.
     */
    private boolean sanitizeAccessTransformer(Path dir) {
        Path atFile = dir.resolve("META-INF").resolve("accesstransformer.cfg");
        if (!Files.isRegularFile(atFile)) {
            return false;
        }

        try {
            String original = Files.readString(atFile, java.nio.charset.StandardCharsets.UTF_8);
            // The class pass is over, so the jar's own classes are named for the class moves here.
            String normalized = prepareAccessTransformer(original, targetMcVersion, classNamesIn(dir)::contains);
            if (!normalized.equals(original)) {
                Files.writeString(atFile, normalized, java.nio.charset.StandardCharsets.UTF_8);
                LOGGER.debug(RetromodLog.DETAIL, "Normalized legacy class descriptors in META-INF/accesstransformer.cfg");
                return true;
            }
        } catch (IOException e) {
            LOGGER.warn("Failed to normalize META-INF/accesstransformer.cfg: {}", e.getMessage());
        }
        return false;
    }

    /** An author's AT as the host reads it, for a path that runs it while its jar's class pass is in scope. */
    public static String prepareAccessTransformer(String content, String targetMcVersion) {
        return prepareAccessTransformer(content, targetMcVersion, null);
    }

    /** The same, where {@code jarDefines} names the jar's own classes, or null to read them from the class pass. */
    public static String prepareAccessTransformer(String content, String targetMcVersion,
            java.util.function.Predicate<String> jarDefines) {
        String normalized = normalizeAccessTransformer(content);
        // A host that runs Mojang member names ignores an entry that names an SRG id.
        if (!hostRunsMojangMemberNames(targetMcVersion)) return normalized;
        String mojang = remapAccessTransformerToMojang(normalized, com.retromod.mapping.SrgToMojangMapper.getInstance());
        // The host also ignores an entry on a class it moved, such as Villager into npc.villager in 26.1, whose
        // FOOD_POINTS Farmer's Delight opens to add its foods.
        RetromodTransformer transformer = RetromodTransformer.getInstance();
        String moved = moveAccessTransformerClasses(mojang, jarDefines == null ? transformer::classRedirectForCurrentMod
                : name -> transformer.classRedirectForJar(name, jarDefines));
        // An entry on a constructor whose descriptor a constructor change replaced would open one the host lacks.
        return moveAccessTransformerConstructors(moved, transformer::constructorDescriptorFor);
    }

    /** Each constructor an AT entry names, under the descriptor the registered constructor changes give it. */
    public static String moveAccessTransformerConstructors(String content, java.util.function.BinaryOperator<String> descriptor) {
        Pattern entry = Pattern.compile("(?m)^(\\s*(?:public|protected|private|default)(?:[+-]f)?\\s+)([\\w$.]+)(\\s+<init>)(\\([^\\s#]*)");
        Matcher matcher = entry.matcher(content);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            String owner = matcher.group(2).replace('.', '/');
            String moved = descriptor.apply(owner, matcher.group(4));
            matcher.appendReplacement(out, Matcher.quoteReplacement(matcher.group(1) + matcher.group(2) + matcher.group(3) + moved));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    /** The classes an extracted jar holds, by internal name. */
    private static java.util.Set<String> classNamesIn(Path dir) throws IOException {
        java.util.Set<String> names = new java.util.HashSet<>();
        try (var files = Files.walk(dir)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".class")).toList()) {
                String relative = dir.relativize(file).toString().replace(File.separatorChar, '/');
                if (!relative.startsWith("META-INF/")) names.add(relative.substring(0, relative.length() - 6));
            }
        }
        return names;
    }

    /** Each class an AT entry names, under the Minecraft name the class moves give it. */
    public static String moveAccessTransformerClasses(String content, java.util.function.UnaryOperator<String> move) {
        Pattern entry = Pattern.compile("(?m)^(\\s*(?:public|protected|private|default)(?:[+-]f)?\\s+)([\\w$.]+)");
        Matcher matcher = entry.matcher(content);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            String binary = matcher.group(2);
            String internal = binary.replace('.', '/');
            String moved = internal;
            // A class can move more than once, as through 26.1 and then 26.2.
            for (int hop = 0; hop < 8; hop++) {
                String next = move.apply(moved);
                if (next == null || next.equals(moved)) break;
                moved = next;
            }
            // Only a move to another Minecraft class counts: a Retromod stand-in is not the host's to open.
            String result = !moved.equals(internal) && moved.startsWith("net/minecraft/") ? moved.replace('/', '.') : binary;
            matcher.appendReplacement(out, Matcher.quoteReplacement(matcher.group(1) + result));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    /** NeoForge runs Mojang member names from 1.20.2 and Forge from 1.20.6. */
    private static boolean hostRunsMojangMemberNames(String targetMcVersion) {
        if (com.retromod.util.McReflect.isNeoForge()) {
            return !RetromodVersion.mcVersionExceeds("1.20.2", targetMcVersion);
        }
        return RetromodVersion.usesOfficialForgeRuntimeNames(targetMcVersion);
    }

    /** Each SRG method or field id an AT entry names, as the Mojang name the host runs. */
    public static String remapAccessTransformerToMojang(String content,
            com.retromod.mapping.SrgToMojangMapper srg) {
        // access, class, then an optional member: a field name or a method name and descriptor.
        Pattern entry = Pattern.compile("(?m)^(\\s*(?:public|protected|private|default)(?:[+-]f)?\\s+\\S+\\s+)"
                + "((?:m_|f_|func_|field_)[\\w$]+)(?=[\\s(]|$)");
        Matcher matcher = entry.matcher(content);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            String name = matcher.group(2);
            int end = matcher.end();
            boolean method = end < content.length() && content.charAt(end) == '(';
            String mojang = (method ? srg.getMethodMap() : srg.getFieldMap()).get(name);
            matcher.appendReplacement(out, Matcher.quoteReplacement(matcher.group(1) + (mojang == null ? name : mojang)));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    /**
     * Remove a trailing descriptor semicolon only from class-only AT entries.
     * Member descriptors legitimately contain semicolons, so those lines must
     * remain byte-for-byte unchanged.
     */
    public static String normalizeAccessTransformer(String content) {
        Pattern legacyClassDescriptor = Pattern.compile(
                "(?m)^(\\s*(?:public|protected|private|default)(?:[+-]f)?\\s+)"
              + "([A-Za-z_$][\\w$]*(?:[./][A-Za-z_$][\\w$]*)*);"
              + "(?=\\s*(?:#.*)?\\r?$)");
        return legacyClassDescriptor.matcher(content).replaceAll("$1$2");
    }

    // --- Runtime transform cache + membership stamp (Sinytra Tier A #1/#2) ---

    /** Manifest attribute stamped on every Retromod-transformed Forge/NeoForge jar. */
    static final String TRANSFORMED_ATTRIBUTE = "Retromod-Transformed";
    /** Suffix of the per-output cache sidecar holding the "version,loader,sha256" key. */
    static final String CACHE_SIDECAR_SUFFIX = ".retromod-cache";

    /** The loader tag folded into the cache key (the transform differs by host). */
    private static String loaderTag() {
        try {
            return com.retromod.util.McReflect.isNeoForge() ? "neoforge" : "forge";
        } catch (Throwable t) {
            return "forge";
        }
    }

    /**
     * The cache key for a source jar: {@code retromodVersion,loader,sha256(source)}, mirroring the
     * AOT key. Returns null if the source can't be hashed (then the cache is simply not used).
     * (adapted from Sinytra Connector (MIT))
     */
    private String transformCacheKey(Path sourceJar) {
        String hash = sha256(sourceJar);
        if (hash == null) return null;
        return RetromodVersion.RETROMOD_VERSION + "," + loaderTag() + "," + targetMcVersion + "," + hash;
    }

    /** The sidecar path for a given transformed output jar. */
    private static Path cacheSidecar(Path outputJar) {
        return outputJar.resolveSibling(outputJar.getFileName().toString() + CACHE_SIDECAR_SUFFIX);
    }

    /** True when the output jar and its sidecar both exist and the sidecar matches the current key. */
    private boolean isCacheUpToDate(Path outputJar, String expectedKey) {
        try {
            Path sidecar = cacheSidecar(outputJar);
            if (!Files.isRegularFile(outputJar, LinkOption.NOFOLLOW_LINKS)
                    || !Files.isRegularFile(sidecar, LinkOption.NOFOLLOW_LINKS)
                    || Files.size(sidecar) > 1024) {
                return false;
            }
            if (!expectedKey.equals(Files.readString(sidecar).trim())) {
                return false;
            }
            try (JarFile jar = new JarFile(outputJar.toFile())) {
                Manifest manifest = readBoundedManifest(jar);
                return manifest != null
                        && "true".equalsIgnoreCase(manifest.getMainAttributes()
                                .getValue(TRANSFORMED_ATTRIBUTE))
                        && targetMcVersion.equals(manifest.getMainAttributes()
                                .getValue("Retromod-Target-Version"));
            }
        } catch (IOException e) {
            return false;
        }
    }

    /** Delete a stale/partial output and its sidecar so a re-transform starts clean. */
    private void invalidateCache(Path outputJar) {
        try {
            Files.deleteIfExists(cacheSidecar(outputJar));
        } catch (IOException ignored) {}
    }

    /** Write the cache sidecar next to a freshly transformed output jar. */
    private void writeCacheSidecar(Path outputJar, String key) {
        Path sidecar = cacheSidecar(outputJar);
        Path parent = sidecar.toAbsolutePath().getParent();
        Path staged = null;
        try {
            if (parent == null) {
                throw new IOException("transform cache sidecar has no parent");
            }
            Files.createDirectories(parent);
            staged = Files.createTempFile(parent,
                    "." + sidecar.getFileName() + ".", ".tmp");
            Files.writeString(staged, key, java.nio.charset.StandardCharsets.UTF_8);
            moveReplacing(staged, sidecar);
        } catch (IOException e) {
            LOGGER.debug("Could not write transform cache sidecar for {}: {}",
                    outputJar.getFileName(), e.getMessage());
        } finally {
            if (staged != null) {
                try {
                    Files.deleteIfExists(staged);
                } catch (IOException ignored) {
                    // A missing cache sidecar only causes a safe rebuild next launch.
                }
            }
        }
    }

    /** SHA-256 hex of a file, or null on error. */
    private static String sha256(Path file) {
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            try (InputStream input = Files.newInputStream(file)) {
                byte[] buffer = new byte[8192];
                int read;
                while ((read = input.read(buffer)) != -1) {
                    digest.update(buffer, 0, read);
                }
            }
            byte[] hash = digest.digest();
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    private static String readJsonFile(Path path, String description) throws IOException {
        return JsonSecurity.readUtf8(path, JsonSecurity.DEFAULT_MAX_BYTES,
                JsonSecurity.DEFAULT_MAX_DEPTH, description);
    }

    /**
     * Add the {@code Retromod-Transformed} manifest attribute to the extracted mod before
     * repackaging, so {@link #isTransformedMod(Path)} (and pitfalls #14/#46 guards) can tell a
     * Retromod-brought mod from a native one. Creates a manifest if the source lacked one.
     */
    private void stampTransformedManifest(Path tempDir, String originalName) throws IOException {
        Path manifestFile = tempDir.resolve("META-INF/MANIFEST.MF");
        Manifest manifest;
        if (Files.exists(manifestFile)) {
            manifest = readBoundedManifest(manifestFile);
        } else {
            manifest = new Manifest();
            manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        }
        manifest.getMainAttributes().putValue(TRANSFORMED_ATTRIBUTE, "true");
        manifest.getMainAttributes().putValue("Retromod-Target-Version",
                ZipSecurity.sanitizeManifestValue(targetMcVersion));
        manifest.getMainAttributes().putValue("Retromod-Original-Jar",
                ZipSecurity.sanitizeManifestValue(originalName));
        // A copy without its client-only code says so, so export and a client refuse it.
        if (strippedForServer.get()) {
            manifest.getMainAttributes().putValue(com.retromod.inplace.TranslatedJarMarkers.DIST,
                    com.retromod.inplace.TranslatedJarMarkers.DEDICATED_SERVER);
        }
        Files.createDirectories(manifestFile.getParent());
        try (OutputStream os = Files.newOutputStream(manifestFile)) {
            manifest.write(os);
        }
    }

    /**
     * Runtime membership predicate: did Retromod transform this jar (Forge/NeoForge or Fabric)?
     * Reads the {@code Retromod-Transformed} manifest attribute stamped at transform time. Used
     * to ensure Retromod never mutates a native mod (pitfalls #14/#46). Returns false on any
     * read error or when the attribute is absent.
     */
    public static boolean isTransformedMod(Path jar) {
        if (jar == null || !Files.isRegularFile(jar, LinkOption.NOFOLLOW_LINKS)) return false;
        try (JarFile jf = new JarFile(jar.toFile())) {
            Manifest mf = readBoundedManifest(jf);
            if (mf == null) return false;
            return "true".equalsIgnoreCase(mf.getMainAttributes().getValue(TRANSFORMED_ATTRIBUTE));
        } catch (IOException e) {
            return false;
        }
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

    /** Writes {@code sourceDir} and the held entries as a jar, then the files {@code streamed} left in the source jar. */
    private void repackageJar(Path sourceDir, Map<String, byte[]> heldEntries, Path outputJar,
            com.retromod.resources.StreamedJarResources streamed) throws IOException {
        Path parent = outputJar.toAbsolutePath().getParent();
        if (parent == null) throw new IOException("JAR output has no parent: " + outputJar);
        Files.createDirectories(parent);
        Path stagedJar = Files.createTempFile(parent,
                "." + outputJar.getFileName() + ".", ".tmp");
        try {
            writeJar(sourceDir, heldEntries, stagedJar, streamed);
            try (JarFile ignored = new JarFile(stagedJar.toFile())) {
                // Opening the completed archive validates its central directory.
            }
            moveReplacing(stagedJar, outputJar);
        } finally {
            Files.deleteIfExists(stagedJar);
        }
    }

    private void writeJar(Path sourceDir, Map<String, byte[]> heldEntries, Path outputJar,
            com.retromod.resources.StreamedJarResources streamedFiles) throws IOException {
        try (JarOutputStream jos = new JarOutputStream(
                new BufferedOutputStream(Files.newOutputStream(outputJar)))) {

            // ZIP directory entries: package resources (ClassLoader.getResources) and classpath
            // scanners (Reflections - YungsApi @AutoRegister) silently find nothing without them.
            com.retromod.util.JarDirectoryEntries.writeAll(jos, sourceDir);
            // Files left in the source jar are copied last, and their folders are listed here.
            java.util.List<String> streamed = streamedFiles == null || streamedFiles.isEmpty()
                    ? java.util.List.of() : streamedFiles.remaining(sourceDir);
            com.retromod.util.JarDirectoryEntries.writeAllForNames(jos, streamed);
            com.retromod.util.JarDirectoryEntries.writeAllForNames(jos, heldEntries.keySet());

            // A source mod's central directory can list an entry twice (or two
            // collide on a case-insensitive FS); the second putNextEntry would throw
            // ZipException. Keep the first, skip dupes.
            Set<String> writtenEntries = new java.util.HashSet<>();

            try (var walk = Files.walk(sourceDir)) {
                for (Path file : walk.filter(Files::isRegularFile).toList()) {
                    String entryName = sourceDir.relativize(file).toString()
                        .replace(File.separator, "/");

                    if (JarSignatureSanitizer.isSigningArtifact(entryName)) {
                        continue;
                    }

                    if (!writtenEntries.add(entryName)) {
                        LOGGER.warn("Skipping duplicate JAR entry from source: {} (keeping first copy)",
                                entryName);
                        continue;
                    }

                    JarEntry entry = new JarEntry(entryName);
                    jos.putNextEntry(entry);
                    if (JarSignatureSanitizer.isManifest(entryName)) {
                        byte[] manifestBytes;
                        try (InputStream input = Files.newInputStream(file)) {
                            manifestBytes = ZipSecurity.safeReadAllBytes(
                                    input, MAX_METADATA_SIZE);
                        }
                        jos.write(JarSignatureSanitizer.sanitizeManifest(manifestBytes));
                    } else {
                        Files.copy(file, jos);
                    }
                    jos.closeEntry();
                }
            }
            // Entries kept in memory follow under their exact names; the manifest on disk is the jar's one.
            for (Map.Entry<String, byte[]> held : heldEntries.entrySet()) {
                String name = held.getKey();
                if (JarSignatureSanitizer.isSigningArtifact(name) || JarSignatureSanitizer.isManifest(name)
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
                streamedFiles.copy(name, jos);
                jos.closeEntry();
            }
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
}
