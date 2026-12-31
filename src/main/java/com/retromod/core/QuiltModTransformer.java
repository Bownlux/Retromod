/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import com.retromod.inplace.WorkFolder;
import com.retromod.util.ArchivePublication;
import com.retromod.util.RetromodLog;
import com.retromod.util.ZipSecurity;
import com.retromod.util.JarSignatureSanitizer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.nio.file.*;
import java.util.HashSet;
import java.util.Set;
import java.util.jar.*;

/**
 * Transforms Quilt mods for newer Minecraft versions. Quilt shares Fabric's bytecode and Mixin
 * system, so this reuses FabricModTransformer and only handles quilt.mod.json separately.
 */
public class QuiltModTransformer {
    
    private static final Logger LOGGER = LoggerFactory.getLogger("Retromod-Quilt");
    private static final int MAX_ENTRY_COUNT = 100_000;
    
    private final String targetMcVersion;
    private final FabricModTransformer fabricTransformer;
    
    public QuiltModTransformer(String targetMcVersion) {
        this.targetMcVersion = targetMcVersion;
        this.fabricTransformer = new FabricModTransformer(targetMcVersion);
    }
    
    public static boolean isQuiltMod(Path jarPath) {
        if (jarPath == null || !Files.isRegularFile(jarPath, LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            return jar.getEntry("quilt.mod.json") != null;
        } catch (Exception e) {
            return false;
        }
    }
    
    /** Runs the Fabric bytecode transform, then patches quilt.mod.json. */
    public Path transformMod(Path sourceJar, Path outputDir) throws IOException {
        return transformMod(sourceJar, outputDir, SyntheticLibraries.NONE);
    }

    /** Like {@link #transformMod(Path, Path)}, reusing the stand-in classes of {@code libraries}. */
    public Path transformMod(Path sourceJar, Path outputDir, SyntheticLibraries libraries)
            throws IOException {
        validateArchiveInput(sourceJar);
        String originalName = sourceJar.getFileName().toString();

        LOGGER.debug(RetromodLog.DETAIL, "Transforming Quilt mod: {}", originalName);

        if (com.retromod.util.OptOutCheck.isOptedOut(sourceJar)) {
            com.retromod.util.OptOutCheck.logSkipped(sourceJar);
            Path passthrough = outputDir.resolve(originalName);
            copyReplacingAtomically(sourceJar, passthrough);
            return passthrough;
        }

        String modMcVersion = extractMinecraftVersion(sourceJar);
        if (fabricTransformer.isNativeVersionMod(modMcVersion)) {
            LOGGER.debug(RetromodLog.DETAIL, "  {} is already for {} - passing through", originalName, targetMcVersion);
            Path directCopy = outputDir.resolve(originalName);
            copyReplacingAtomically(sourceJar, directCopy);
            return directCopy;
        }

        // The Quilt metadata pass unpacks the translated jar again, under the same allowance.
        try (com.retromod.util.ArchiveLimits.Scope admitted = ArchiveAdmission.admit(sourceJar)) {
            return transformStaged(sourceJar, outputDir, modMcVersion, libraries);
        }
    }

    private Path transformStaged(Path sourceJar, Path outputDir, String modMcVersion,
            SyntheticLibraries libraries) throws IOException {
        Path stagingDirectory = createOutputStagingDirectory(outputDir);
        try {
            Path transformed = fabricTransformer.transformModWithAuthoritativeMinecraftVersion(
                sourceJar, stagingDirectory, modMcVersion, libraries);
            if (transformed == null || !Files.isRegularFile(
                    transformed, LinkOption.NOFOLLOW_LINKS)) {
                return transformed;
            }

            updateQuiltModJson(transformed);
            Path published = outputDir.toAbsolutePath().resolve(transformed.getFileName());
            moveReplacingAtomically(transformed, published);
            ModHealthChecker.relocateTransformedPath(transformed, published);
            return published;
        } finally {
            ModHealthChecker.forgetTransformedPathsUnder(stagingDirectory);
            deleteDirectory(stagingDirectory);
        }
    }
    
    protected void updateQuiltModJson(Path jarPath) throws IOException {
        Path tempDir = WorkFolder.createTempDirectory("retromod-quilt-");

        try {
            java.util.List<String> copied = new java.util.ArrayList<>();
            java.util.Map<String, byte[]> held = unpack(jarPath, tempDir, copied);

            Path quiltJson = tempDir.resolve("quilt.mod.json");
            if (Files.isRegularFile(quiltJson, LinkOption.NOFOLLOW_LINKS)) {
                String content;
                try (InputStream input = Files.newInputStream(quiltJson)) {
                    content = new String(ZipSecurity.safeReadAllBytes(
                        input, QuiltMetadataCompat.MAX_METADATA_BYTES),
                        java.nio.charset.StandardCharsets.UTF_8);
                }
                content = updateVersionInQuiltJson(content);
                Files.writeString(quiltJson, content,
                    java.nio.charset.StandardCharsets.UTF_8);
            }

            repackJar(tempDir, held, jarPath, copied);
        } finally {
            deleteDirectory(tempDir);
        }
    }

    /** Unpacks the jar into a folder, lists the large files left for repacking, and returns the entries kept in memory. */
    java.util.Map<String, byte[]> unpack(Path jarPath, Path tempDir, java.util.List<String> copied) throws IOException {
        // A mod entry can misreport its size, so count bytes actually decompressed.
        long quiltTotalSize = 0;
        long maxTotal = com.retromod.util.ArchiveLimits.maxTotalBytes();
        var caseSafe = new com.retromod.util.CaseSafeExtraction(String.valueOf(jarPath.getFileName()));
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            validateArchiveEntries(jar);
            var entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                String entryName = canonicalEntryName(entry.getName());
                Path outPath = ZipSecurity.safeResolve(tempDir, entryName);
                if (entry.isDirectory()) {
                    if (caseSafe.claim(entryName)) Files.createDirectories(outPath);
                } else if (copiedAtRepack(entryName, entry)) {
                    // This pass rewrites only quilt.mod.json, so a file too large to unpack is copied.
                    copied.add(entryName);
                    quiltTotalSize += entry.getSize();
                    if (quiltTotalSize > maxTotal) {
                        throw FabricModTransformer.totalExceeded(jarPath, maxTotal, quiltTotalSize);
                    }
                } else {
                    // A path that differs only in case from an earlier one stays in memory, as on the Fabric pass.
                    boolean onDisk = caseSafe.claim(entryName);
                    if (onDisk) Files.createDirectories(outPath.getParent());
                    long writtenBytes;
                    try (InputStream is = jar.getInputStream(entry)) {
                        long entryLimit = entryName.equals("quilt.mod.json")
                            ? QuiltMetadataCompat.MAX_METADATA_BYTES
                            : com.retromod.util.ArchiveLimits.entryLimit(entryName, maxTotal - quiltTotalSize);
                        writtenBytes = onDisk
                            ? ZipSecurity.copyBounded(is, outPath, entryLimit, entryName)
                            : caseSafe.hold(entryName, is, entryLimit);
                    }
                    quiltTotalSize += writtenBytes;
                    if (quiltTotalSize > maxTotal) {
                        throw FabricModTransformer.totalExceeded(jarPath, maxTotal, quiltTotalSize);
                    }
                }
            }
        }
        return caseSafe.held();
    }

    /** Whether the metadata pass copies an entry from the jar instead of unpacking it: a large file it never reads. */
    private static boolean copiedAtRepack(String entryName, JarEntry entry) throws IOException {
        return entry.getSize() > ZipSecurity.DEFAULT_MAX_ENTRY_SIZE && entryName.equals(entry.getName())
                && !entryName.equals("quilt.mod.json") && !JarSignatureSanitizer.isManifest(entryName);
    }
    
    String updateVersionInQuiltJson(String content) throws IOException {
        String updated = QuiltMetadataCompat.updateMinecraftVersion(content, targetMcVersion);
        if (!updated.equals(content)) {
            LOGGER.debug("Updated quilt.mod.json for Minecraft {}", targetMcVersion);
        }
        return updated;
    }
    
    private String extractMinecraftVersion(Path jarPath) throws IOException {
        validateArchiveInput(jarPath);
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            validateArchiveEntries(jar);
            var entry = jar.getEntry("quilt.mod.json");
            if (entry != null) {
                try (InputStream is = jar.getInputStream(entry)) {
                    return QuiltMetadataCompat.readMinecraftVersion(is);
                }
            }
        }
        return null;
    }

    private static void validateArchiveEntries(JarFile jar) throws IOException {
        if (jar.size() > MAX_ENTRY_COUNT) {
            throw new IOException("Quilt mod contains more than "
                + MAX_ENTRY_COUNT + " entries");
        }
        Set<String> entryNames = new HashSet<>();
        var entries = jar.entries();
        while (entries.hasMoreElements()) {
            var entry = entries.nextElement();
            String canonical = canonicalEntryName(entry.getName());
            // A merged fat jar repeats folder entries, which carry no content.
            ZipSecurity.firstSighting(entryNames, canonical, entry.isDirectory(),
                    () -> "Quilt mod contains a duplicate normalized entry: " + canonical);
        }
    }

    private static String canonicalEntryName(String entryName) throws IOException {
        ZipSecurity.safeEntryName(entryName);
        String normalizedSlashes = entryName.replace('\\', '/');
        StringBuilder canonical = new StringBuilder();
        for (String part : normalizedSlashes.split("/")) {
            if (part.isEmpty() || part.equals(".")) continue;
            if (canonical.length() > 0) canonical.append('/');
            canonical.append(part);
        }
        if (canonical.length() == 0) {
            throw new IOException("Quilt mod contains an empty normalized entry name");
        }
        return canonical.toString();
    }

    private static void validateArchiveInput(Path jarPath) throws IOException {
        if (jarPath == null || !Files.isRegularFile(jarPath, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Quilt mod input is not a regular file: " + jarPath);
        }
    }

    private void repackJar(Path sourceDir, java.util.Map<String, byte[]> heldEntries, Path targetJar,
            java.util.List<String> copied) throws IOException {
        Path parent = targetJar.toAbsolutePath().getParent();
        if (parent == null) throw new IOException("Quilt jar has no parent: " + targetJar);
        Path staged = Files.createTempFile(parent,
                "." + targetJar.getFileName() + ".", ".tmp");
        try {
            try (var jos = new java.util.jar.JarOutputStream(Files.newOutputStream(staged))) {

                // ZIP directory entries keep package resource and classpath scans working.
                com.retromod.util.JarDirectoryEntries.writeAll(jos, sourceDir);
                com.retromod.util.JarDirectoryEntries.writeAllForNames(jos, copied);
                com.retromod.util.JarDirectoryEntries.writeAllForNames(jos, heldEntries.keySet());

                try (var stream = Files.walk(sourceDir)) {
                    for (Path path : stream
                            .filter(p -> Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS))
                            .toList()) {
                        String entryName = sourceDir.relativize(path).toString().replace("\\", "/");
                        if (JarSignatureSanitizer.isSigningArtifact(entryName)) {
                            continue;
                        }
                        jos.putNextEntry(new JarEntry(ZipSecurity.safeEntryName(entryName)));
                        if (JarSignatureSanitizer.isManifest(entryName)) {
                            byte[] manifestBytes;
                            try (InputStream input = Files.newInputStream(path)) {
                                manifestBytes = ZipSecurity.safeReadAllBytes(
                                        input, QuiltMetadataCompat.MAX_METADATA_BYTES);
                            }
                            jos.write(JarSignatureSanitizer.sanitizeManifest(manifestBytes));
                        } else {
                            Files.copy(path, jos);
                        }
                        jos.closeEntry();
                    }
                }
                // Entries kept in memory follow under their exact names; the manifest on disk is the jar's one.
                for (java.util.Map.Entry<String, byte[]> held : heldEntries.entrySet()) {
                    String name = held.getKey();
                    if (JarSignatureSanitizer.isSigningArtifact(name) || JarSignatureSanitizer.isManifest(name)) continue;
                    jos.putNextEntry(new JarEntry(name));
                    jos.write(held.getValue());
                    jos.closeEntry();
                }
                // The large files left in the jar follow, each bounded by the size it declares.
                try (JarFile source = new JarFile(targetJar.toFile())) {
                    for (String name : copied) {
                        if (JarSignatureSanitizer.isSigningArtifact(name)) continue;
                        JarEntry entry = source.getJarEntry(name);
                        if (entry == null) throw new IOException("Quilt mod lost entry " + name + " while repacking");
                        jos.putNextEntry(new JarEntry(name));
                        try (InputStream input = source.getInputStream(entry)) {
                            ZipSecurity.copyBounded(input, jos, entry.getSize(), name);
                        }
                        jos.closeEntry();
                    }
                }
            }
            try (JarFile ignored = new JarFile(staged.toFile())) {
                // Validate the completed central directory before replacement.
            }
            try {
                Files.move(staged, targetJar, StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(staged, targetJar, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(staged);
        }
    }

    private static void copyReplacingAtomically(Path source, Path target) throws IOException {
        ArchivePublication.copyReplacing(source, target);
    }

    private static Path createOutputStagingDirectory(Path outputDir) throws IOException {
        Path normalizedOutput = outputDir.toAbsolutePath().normalize();
        Files.createDirectories(normalizedOutput);
        Path parent = normalizedOutput.getParent();
        if (parent == null) {
            throw new IOException("Quilt mod output directory has no parent: " + outputDir);
        }
        return Files.createTempDirectory(parent, ".retromod-quilt-output-");
    }

    private static void moveReplacingAtomically(Path source, Path target) throws IOException {
        ArchivePublication.moveReplacing(source, target);
    }

    private void deleteDirectory(Path dir) {
        try (var stream = Files.walk(dir)) {
            stream.sorted((a, b) -> -a.compareTo(b))
                  .forEach(p -> { try { Files.delete(p); } catch (Exception e) {} });
        } catch (Exception e) {
            // ignore
        }
    }
}
