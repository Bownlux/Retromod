/*
 * Retromod - per-mod synthetic-class embedding.
 * Copyright (c) 2026 Bownlux. MIT License.
 */
package com.retromod.core;

import com.retromod.shim.common.embedded.LegacyBlockProperties;
import com.retromod.shim.common.embedded.LegacyEnchantmentRegistry;
import com.retromod.shim.common.embedded.LegacyLog;
import com.retromod.shim.common.embedded.LegacyPublicMethods;
import com.retromod.util.JarSignatureSanitizer;
import com.retromod.util.RetromodLog;
import com.retromod.util.ZipSecurity;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Embeds Retromod's registered synthetic classes (ASM-generated polyfills for deleted MC or
 * loader classes) and the compiled helpers {@link CompiledHelpers} picks into the transformed mods
 * that reference them, and rewrites those references to the embedded copies.
 *
 * <p>Each copy goes under {@code com/retromod/embedded/<mod-key>/}, unique per mod. Embedding at
 * the original name would split-package with loader-owned modules on Forge/NeoForge. On Fabric,
 * Knot could resolve another mod's older copy of the same generated class instead.
 */
public final class SyntheticEmbedder {

    private static final Logger LOGGER = LoggerFactory.getLogger("Retromod");
    private static final int MAX_ARCHIVE_ENTRIES = 100_000;
    /** Retromod-owned package root for embedded synthetics. */
    public static final String PREFIX = "com/retromod/embedded/";
    /** Helpers any compiled helper may call; each travels with every synthetic that names it. */
    private static final Map<String, Class<?>> SHARED_HELPERS = Map.of(
            LegacyLog.class.getName().replace('.', '/'), LegacyLog.class,
            LegacyPublicMethods.class.getName().replace('.', '/'), LegacyPublicMethods.class,
            // The loaded world's registries, which rebuilt and generated classes read through its view.
            LegacyEnchantmentRegistry.class.getName().replace('.', '/'), LegacyEnchantmentRegistry.class,
            // The map color guard the registry id bridges' block factories call, which older steps registered.
            LegacyBlockProperties.class.getName().replace('.', '/'), LegacyBlockProperties.class);
    private static final String RETROMOD_ROOT = "com/retromod/";
    /**
     * Retromod's own packages under com/retromod: its sources, the classes it generates, and the
     * copies it embeds. The test mods and the test library live under com/retromod too, as mods.
     */
    static final List<String> OWN_PACKAGES = List.of("agent", "aot", "archive", "boot", "cli", "compat", "core",
            "embedded", "embedder", "generated", "gui", "inplace", "legacy", "legacyapi", "loaderapi", "locator",
            "mapping", "mixin", "polyfill", "resources", "security", "shim", "util", "virtual");

    private SyntheticEmbedder() {}

    /** Whether a class is Retromod's own code rather than a mod's, decided by package, never by the com/retromod prefix alone. */
    public static boolean isRetromodClass(String internalName) {
        if (internalName == null || !internalName.startsWith(RETROMOD_ROOT)) return false;
        int end = internalName.indexOf('/', RETROMOD_ROOT.length());
        return end > 0 && OWN_PACKAGES.contains(internalName.substring(RETROMOD_ROOT.length(), end));
    }

    /** Result of embedding synthetics into an in-memory JAR. */
    public record ByteEmbeddingResult(byte[] jarBytes, int embeddedCount, boolean succeeded) {}

    /**
     * Register one of Retromod's compiled helper classes for per-mod embedding.
     *
     * <p>{@link VersionShim#getShimClasses()} is useful for reporting, but the embedder works from
     * the transformer's registered byte arrays and from {@link CompiledHelpers}, which covers only
     * helpers in an {@code embedded} package and a short list of others. A redirect to any other
     * compiled helper has to register it here, or an offline transform leaves a Retromod-only call
     * owner in the output jar.
     *
     * @return true when the class was already registered or its bytes were loaded successfully
     */
    public static boolean registerClassResource(
            RetromodTransformer transformer, String internalName, Class<?> resourceAnchor) {
        if (transformer == null || internalName == null || resourceAnchor == null) return false;
        if (transformer.getSyntheticClasses().containsKey(internalName)) return true;
        try (var in = resourceAnchor.getClassLoader().getResourceAsStream(internalName + ".class")) {
            if (in == null) {
                LOGGER.warn("Could not find compatibility class resource {}.class", internalName);
                return false;
            }
            transformer.registerSyntheticClass(internalName, in.readAllBytes());
            return true;
        } catch (IOException e) {
            LOGGER.warn("Could not register compatibility class {}: {}", internalName, e.toString());
            return false;
        }
    }

    /** Registers the shared helpers a new synthetic names, so a mod's copy never calls one left behind. */
    static void registerSharedHelpers(RetromodTransformer transformer, String internalName, byte[] bytes) {
        String text = null;
        for (Map.Entry<String, Class<?>> helper : SHARED_HELPERS.entrySet()) {
            if (helper.getKey().equals(internalName) || transformer.getSyntheticClasses().containsKey(helper.getKey())) {
                continue;
            }
            // Class names sit in the constant pool as plain ASCII, so a text search finds a reference.
            if (text == null) text = new String(bytes, StandardCharsets.ISO_8859_1);
            if (text.contains(helper.getKey())) registerClassResource(transformer, helper.getKey(), helper.getValue());
        }
    }

    /**
     * Embed every registered synthetic that {@code modDir}'s classes reference and rewrite those
     * references to the embedded copies.
     *
     * @param modDir    extracted mod directory (classes at their package paths)
     * @param uniqueKey per-mod identifier (mod id or jar name) keeping the embedded package distinct
     * @return number of synthetics embedded (0 if none referenced / none registered / error)
     */
    /**
     * The relocation map plus the Minecraft class moves registered for this target.
     *
     * <p>A synthetic is compiled against the Minecraft version Retromod was built for, so its own
     * references age exactly like a mod's do. Minecraft 26.3 moved
     * {@code com/mojang/blaze3d/PrimitiveTopology} and {@code VertexFormat} into
     * {@code com/mojang/renderpearl}, and a render synthetic that still named the old owners would
     * fail to link on that host even though the mod it was embedded for was translated correctly.
     *
     * <p>Relocation wins over a class move, because a synthetic's new home is decided here. A move
     * whose destination is itself a relocated synthetic is composed through to that new home so the
     * result never names a class that the embedding just renamed.
     */
    private static Map<String, String> syntheticRemapping(
            Map<String, String> relocation, RetromodTransformer transformer) {
        // A move limited to older mods marks a name the host has again, which a synthetic means as the host's.
        return withClassMoves(relocation, transformer.getClassRedirectsForHostCode());
    }

    /** The relocation map plus only the class moves the current mod takes, for the mod's own classes. */
    private static Map<String, String> modClassRemapping(
            Map<String, String> relocation, RetromodTransformer transformer, Set<String> ownClassNames) {
        // A move limited to older mods, such as Forge 1.20.1's PacketDistributor, was left out of
        // a newer mod by the class pass on purpose, so this pass must not put it back. Nor may it
        // move a class the jar defines, which the class pass kept.
        Map<String, String> movesTaken = new HashMap<>();
        Map<String, String> moves = transformer.getClassRedirects();
        for (String moved : moves.keySet()) {
            // The class pass already applied the Minecraft rename table, except to a mixin it keeps inert.
            if (transformer.isMojangClassRename(moved)) continue;
            if (!transformer.classRedirectForJar(moved, ownClassNames::contains).equals(moved)) {
                // The move as the current mod's own chain registered it, not the last step's.
                String target = moves.get(moved);
                if (target != null) movesTaken.put(moved, target);
            }
        }
        return withClassMoves(relocation, movesTaken);
    }

    /** The remapper for a class of the mod's Forge branch, which kept its Forge names in the class pass. */
    private static Remapper forgeBranchRemapper(Set<String> forgeBranch, Remapper remapper,
            Map<String, String> relocation, RetromodTransformer transformer, Set<String> ownClassNames) {
        if (forgeBranch.isEmpty()) return remapper;
        // The same rule as the class pass: inside the scope every Forge name is kept, and only stand-ins move.
        try (ForgeBranchGuard.ClassScope branch = ForgeBranchGuard.enterBranch()) {
            return new SimpleRemapper(modClassRemapping(relocation, transformer, ownClassNames));
        }
    }

    private static Map<String, String> withClassMoves(
            Map<String, String> relocation, Map<String, String> classMoves) {
        if (classMoves == null || classMoves.isEmpty()) return relocation;

        Map<String, String> combined = new HashMap<>();
        for (Map.Entry<String, String> move : classMoves.entrySet()) {
            if (relocation.containsKey(move.getKey())) continue;
            // A mod class follows a chain of moves over repeated passes; a stand-in gets one pass,
            // so it takes the end of the chain, such as a 1.20.1 name moved again in 26.1 and 26.2.
            String last = lastMove(classMoves, move.getValue());
            combined.put(move.getKey(), relocation.getOrDefault(last, last));
        }
        combined.putAll(relocation);
        return combined;
    }

    /** Where {@code name} ends up after every chained class move, stopping at a cycle. */
    private static String lastMove(Map<String, String> classMoves, String name) {
        Set<String> seen = new HashSet<>();
        String current = name;
        while (classMoves.containsKey(current) && seen.add(current)) {
            current = classMoves.get(current);
        }
        return current;
    }

    public static int embed(Path modDir, String uniqueKey, RetromodTransformer transformer) {
        return embed(modDir, uniqueKey, transformer, SyntheticLibraries.NONE);
    }

    /**
     * Like {@link #embed(Path, String, RetromodTransformer)}, but a stand-in this mod hands to or
     * takes from a library it builds on is taken from that library instead of embedded. See
     * {@link SyntheticLibraries}.
     *
     * @return number of synthetics embedded into this mod; reused ones are not counted
     */
    public static int embed(Path modDir, String uniqueKey, RetromodTransformer transformer,
            SyntheticLibraries libraries) {
        return embed(modDir, Map.of(), uniqueKey, transformer, libraries);
    }

    /** Like the above, also for the classes among {@code heldEntries}; their rewritten bytes go back into the map. */
    public static int embed(Path modDir, Map<String, byte[]> heldEntries, String uniqueKey,
            RetromodTransformer transformer, SyntheticLibraries libraries) {
        Map<String, byte[]> synthetics = transformer.getSyntheticClassesForHost();
        // The jars this mod bundles are libraries too, under the installed ones: a stand-in handed to one takes its copy.
        try (BundledJars bundled = BundledJars.inFolder(modDir)) {
            SyntheticLibraries linked = bundled.under(libraries);
            final List<Path> classFiles;
            try (var s = Files.walk(modDir)) {
                classFiles = s.filter(p -> p.toString().endsWith(".class"))
                        .filter(p -> !p.toString().contains("META-INF"))
                        .toList();
            }

            // which registered synthetics does this mod reference?
            Set<String> referenced = new HashSet<>();
            // The mod's classes are kept only when a library could lend it stand-ins; their names always.
            boolean linking = linked != null && !linked.isEmpty();
            Map<String, byte[]> ownClasses = new HashMap<>();
            Set<String> ownClassNames = new HashSet<>();
            for (Path cf : classFiles) {
                try {
                    byte[] bytes = Files.readAllBytes(cf);
                    String relative = modDir.relativize(cf).toString().replace('\\', '/');
                    String className = relative.substring(0, relative.length() - ".class".length());
                    ownClassNames.add(className);
                    if (linking) ownClasses.put(className, bytes);
                    referenced.addAll(referencedClasses(bytes));
                } catch (IOException ignored) {
                }
            }
            for (Map.Entry<String, byte[]> held : heldEntries.entrySet()) {
                String className = com.retromod.util.CaseSafeExtraction.className(held.getKey());
                if (className == null) continue;
                ownClassNames.add(className);
                if (linking) ownClasses.put(className, held.getValue());
                referenced.addAll(referencedClasses(held.getValue()));
            }
            // Retromod's compiled helpers the mod calls travel with it too, so it runs without Retromod.
            synthetics = CompiledHelpers.withHelpers(synthetics, referenced);
            referenced.retainAll(synthetics.keySet());
            if (referenced.isEmpty()) return 0;
            expandTransitively(referenced, synthetics, transformer.getClassRedirectsForHostCode());

            String base = embeddedBase(uniqueKey);
            Relocation relocation = relocate(base, referenced, ownClasses, synthetics, linked);
            Map<String, String> rename = relocation.names();
            Remapper remapper = new SimpleRemapper(modClassRemapping(rename, transformer, ownClassNames));
            Set<String> forgeBranch = transformer.forgeBranchClasses();
            Remapper branchRemapper = forgeBranchRemapper(forgeBranch, remapper, rename, transformer, ownClassNames);
            Remapper syntheticRemapper = memberAware(
                    new SimpleRemapper(syntheticRemapping(rename, transformer)), synthetics, transformer);

            // Calls and overrides crossing into a library that took another copy convert the value there.
            StandInAdapters adapters = adaptersFor(base, relocation, referenced, ownClasses, synthetics, linked);
            if (adapters != null) readMixinConfigs(modDir, adapters);
            Map<Path, byte[]> rewrittenClasses = new HashMap<>();
            for (Path cf : classFiles) {
                byte[] in = Files.readAllBytes(cf);
                byte[] source = adapters == null ? in : adapters.rewrite(in, ownClasses);
                String relative = modDir.relativize(cf).toString().replace('\\', '/');
                String className = relative.substring(0, relative.length() - ".class".length());
                byte[] out = remap(source, forgeBranch.contains(className) ? branchRemapper : remapper);
                if (!Arrays.equals(in, out)) rewrittenClasses.put(cf, out);
            }
            Map<String, byte[]> rewrittenHeld = new HashMap<>();
            for (Map.Entry<String, byte[]> held : heldEntries.entrySet()) {
                String className = com.retromod.util.CaseSafeExtraction.className(held.getKey());
                if (className == null) continue;
                byte[] in = held.getValue();
                byte[] source = adapters == null ? in : adapters.rewrite(in, ownClasses);
                byte[] out = remap(source, forgeBranch.contains(className) ? branchRemapper : remapper);
                if (!Arrays.equals(in, out)) rewrittenHeld.put(held.getKey(), out);
            }
            // The adapters are known once every class is rewritten, since only the ones in use are added.
            Map<Path, byte[]> embeddedOutputs = new HashMap<>();
            Map<String, byte[]> added = new HashMap<>();
            for (String n : relocation.local()) added.put(rename.get(n), remap(synthetics.get(n), syntheticRemapper));
            if (adapters != null) {
                adapters.adapters().forEach((name, bytes) -> added.put(name, remap(bytes, remapper)));
            }
            for (Map.Entry<String, byte[]> generated : added.entrySet()) {
                Path target = ZipSecurity.safeResolve(modDir, generated.getKey() + ".class");
                if (Files.exists(target, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("synthetic output collides with an existing mod class: "
                            + modDir.relativize(target));
                }
                embeddedOutputs.put(target, generated.getValue());
            }
            // A rebuilt class that needs a hook in the game brings a mixin of Retromod's, listed in the mod's toml.
            Map<String, byte[]> mixins = !EmbeddedMixins.needed(relocation.local()) ? Map.of()
                    : EmbeddedMixins.entries(base, relocation.local(), rename, tomls(modDir), uniqueKey);
            for (Map.Entry<String, byte[]> entry : mixins.entrySet()) {
                Path target = ZipSecurity.safeResolve(modDir, entry.getKey());
                if (!EmbeddedMixins.isToml(entry.getKey()) && Files.exists(target, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("Retromod's mixin collides with an existing mod file: " + entry.getKey());
                }
                embeddedOutputs.put(target, entry.getValue());
            }
            for (Map.Entry<Path, byte[]> output : embeddedOutputs.entrySet()) {
                Files.createDirectories(output.getKey().getParent());
                Files.write(output.getKey(), output.getValue());
            }
            for (Map.Entry<Path, byte[]> output : rewrittenClasses.entrySet()) {
                Files.write(output.getKey(), output.getValue());
            }
            rewrittenHeld.forEach(heldEntries::put);
            byte[] links = linksFile(relocation, adapters, bundled);
            if (links != null) {
                Path linksFile = ZipSecurity.safeResolve(modDir, SyntheticLibraries.LINKS_ENTRY);
                Files.createDirectories(linksFile.getParent());
                Files.write(linksFile, links);
            }
            relocation.log("'" + uniqueKey + "'", base);
            return relocation.local().size();
        } catch (Exception e) {
            LOGGER.warn("Synthetic embedding skipped for '{}': {}", uniqueKey, e.toString());
            return 0;
        }
    }

    /** Whether extracted classes still point at any unrelocated registered synthetic. */
    static boolean hasRegisteredSyntheticReferences(
            Path modDir, RetromodTransformer transformer) throws IOException {
        return hasRegisteredSyntheticReferences(modDir, Map.of(), transformer);
    }

    /** The same check, also over the classes among {@code heldEntries}, kept in memory beside {@code modDir}. */
    static boolean hasRegisteredSyntheticReferences(Path modDir, Map<String, byte[]> heldEntries,
            RetromodTransformer transformer) throws IOException {
        Set<String> registered = transformer.getSyntheticClasses().keySet();
        if (registered.isEmpty()) return false;
        for (Map.Entry<String, byte[]> held : heldEntries.entrySet()) {
            if (com.retromod.util.CaseSafeExtraction.className(held.getKey()) == null) continue;
            Set<String> references = referencedClasses(held.getValue());
            for (String internalName : registered) {
                if (references.contains(internalName)) return true;
            }
        }
        try (var files = Files.walk(modDir)) {
            for (Path classFile : files.filter(path -> path.toString().endsWith(".class"))
                    .filter(path -> !path.toString().contains("META-INF"))
                    .toList()) {
                Set<String> references = referencedClasses(Files.readAllBytes(classFile));
                for (String internalName : registered) {
                    if (references.contains(internalName)) return true;
                }
            }
        }
        return false;
    }

    /**
     * A synthetic may reference OTHER registered synthetics (e.g. the Forge 26.2 LegacyEventBus
     * bridge constructs ReflectedConsumer, which no mod class names directly). Expand the
     * mod-referenced set to its transitive closure so an embedded copy never dangles on a
     * helper that was renamed away with it - or worse, never embedded at all.
     */
    private static void expandTransitively(Set<String> referenced, Map<String, byte[]> synthetics,
            Map<String, String> classMoves) {
        java.util.ArrayDeque<String> work = new java.util.ArrayDeque<>(referenced);
        while (!work.isEmpty()) {
            byte[] bytes = synthetics.get(work.poll());
            if (bytes == null) continue;
            for (String dep : referencedClasses(bytes)) {
                // The embedded copy takes every class move to its end (syntheticRemapping), so a
                // name that ends at a stand-in needs that stand-in too. LegacyLootTypes builds
                // LootItemFunctionType, which 26.1 and newer redirect to Retromod's stand-in.
                // Any registered synthetic counts, as get answers: the game also holds those an older step registered.
                String moved = synthetics.get(dep) != null || classMoves == null
                        ? dep : lastMove(classMoves, dep);
                if (synthetics.get(moved) != null && referenced.add(moved)) work.add(moved);
            }
        }
    }

    /**
     * Jar-based variant for the offline CLI/AOT paths: reads {@code jarPath}, embeds the referenced
     * synthetics, rewrites references, and writes the jar back. Uses {@code Zip*Stream} so
     * {@code META-INF/MANIFEST.MF} and every other entry survive.
     */
    public static int embedIntoJar(Path jarPath, String uniqueKey, RetromodTransformer transformer) {
        return embedIntoJar(jarPath, uniqueKey, transformer, SyntheticLibraries.NONE);
    }

    /** Jar-based {@link #embed(Path, String, RetromodTransformer, SyntheticLibraries)}. */
    public static int embedIntoJar(Path jarPath, String uniqueKey, RetromodTransformer transformer,
            SyntheticLibraries libraries) {
        try {
            return embedIntoJarChecked(jarPath, uniqueKey, transformer, libraries);
        } catch (Exception e) {
            LOGGER.warn("Could not add compatibility classes to '{}': {}", uniqueKey, e.toString());
            return 0;
        }
    }

    /** Embeds like {@code embedIntoJar}, but deletes and reports a jar that still names a stand-in. */
    public static int embedIntoJarOrDiscard(Path jarPath, String uniqueKey,
            RetromodTransformer transformer, SyntheticLibraries libraries) throws IOException {
        Exception failure = null;
        int embedded = 0;
        try {
            embedded = embedIntoJarChecked(jarPath, uniqueKey, transformer, libraries);
        } catch (Exception e) {
            LOGGER.warn("Could not add compatibility classes to '{}': {}", uniqueKey, e.toString());
            failure = e;
        }
        // The scan decides: a failed embed is harmless when the jar never named a stand-in.
        Map<String, byte[]> synthetics = transformer.getSyntheticClasses();
        String leftover = firstRegisteredReference(jarPath, synthetics == null ? Set.of() : synthetics.keySet());
        if (leftover == null) return embedded;
        // Nothing defines a stand-in at runtime, so this jar would fail with NoClassDefFoundError.
        Files.deleteIfExists(jarPath);
        String cause = failure == null ? "it was left unrelocated"
                : failure.getMessage() != null ? failure.getMessage() : failure.getClass().getSimpleName();
        throw new IOException(jarPath.getFileName() + " still uses Retromod's compatibility class "
                + leftover.replace('/', '.') + ", which could not be added to it (" + cause
                + "). Retromod removed this translated jar rather than keep one that names a missing class.");
    }

    /** The first registered stand-in a class in {@code jarPath} names, or null. */
    private static String firstRegisteredReference(Path jarPath, Set<String> registered)
            throws IOException {
        if (registered.isEmpty() || !Files.exists(jarPath)) return null;
        int count = 0;
        long total = 0;
        // Read with the same bounds as the embed itself.
        try (var zis = new java.util.zip.ZipInputStream(Files.newInputStream(jarPath))) {
            for (java.util.zip.ZipEntry e; (e = zis.getNextEntry()) != null; ) {
                if (++count > MAX_ARCHIVE_ENTRIES) {
                    throw new IOException("jar has too many entries to check for compatibility classes: "
                            + jarPath.getFileName());
                }
                if (e.isDirectory() || !e.getName().endsWith(".class")) continue;
                byte[] data = ZipSecurity.safeReadAllBytes(zis);
                total += data.length;
                if (total > ZipSecurity.DEFAULT_MAX_TOTAL_SIZE) {
                    throw new IOException("jar is too large to check for compatibility classes: "
                            + jarPath.getFileName());
                }
                for (String reference : referencedClasses(data)) {
                    if (registered.contains(reference)) return reference;
                }
            }
        }
        return null;
    }

    private static int embedIntoJarChecked(Path jarPath, String uniqueKey,
            RetromodTransformer transformer, SyntheticLibraries libraries) throws IOException {
        Map<String, byte[]> synthetics = transformer.getSyntheticClassesForHost();
        // A null value is an entry the embed copies unchanged, streamed from the jar when it is written.
        java.util.LinkedHashMap<String, byte[]> entries = new java.util.LinkedHashMap<>();
        Set<String> canonicalNames = new HashSet<>();
        long maxTotal = com.retromod.util.ArchiveLimits.maxTotalBytes();
        long total = 0;
        Path targetJar = jarPath.toAbsolutePath().normalize();
        if (Files.isSymbolicLink(targetJar)) {
            throw new IOException("refusing to replace symlinked mod jar: " + targetJar);
        }
        ZipSecurity.validateNotSymlink(targetJar);
        Path tmp;
        Relocation relocation;
        String base;
        try (var zip = new java.util.zip.ZipFile(targetJar.toFile()); BundledJars bundled = BundledJars.inJar(zip)) {
            // The jars this one bundles are libraries too, under the installed ones: a stand-in handed to one takes its copy.
            SyntheticLibraries linked = bundled.under(libraries);
            for (var all = zip.entries(); all.hasMoreElements(); ) {
                java.util.zip.ZipEntry e = all.nextElement();
                if (entries.size() >= MAX_ARCHIVE_ENTRIES) {
                    throw new IOException("jar has too many entries during synthetic embed: "
                            + jarPath.getFileName());
                }
                String entryName = validateEntryName(e.getName(), e.isDirectory());
                // A merged fat jar repeats folder entries, which carry no content.
                String canonicalName = ZipSecurity.canonicalEntryName(entryName);
                if (!ZipSecurity.firstSighting(canonicalNames, canonicalName, e.isDirectory(),
                        () -> "jar contains duplicate normalized entry during synthetic embed: " + entryName)) {
                    continue;
                }
                // Only classes, mixin configs, the manifest and the tomls are read now; the rest stream on write.
                // The aggregate cap stops a many-entry decompression bomb. On overflow, bail: the
                // outer catch returns 0 and the original jar is untouched, since writes go through
                // the temp-then-move below.
                byte[] data;
                if (e.isDirectory()) {
                    data = new byte[0];
                } else if (keptInMemory(entryName)) {
                    try (var input = zip.getInputStream(e)) {
                        data = ZipSecurity.safeReadAllBytes(input, entryName.endsWith(".class")
                                ? ZipSecurity.MAX_CLASS_ENTRY_SIZE : ZipSecurity.DEFAULT_MAX_ENTRY_SIZE);
                    }
                    total += data.length;
                } else {
                    data = null;
                }
                if (total > maxTotal) {
                    throw new java.io.IOException("jar exceeds max total size during synthetic embed: "
                            + jarPath.getFileName());
                }
                // directory entries are retained: dropping them breaks package-resource
                // lookups and classpath scanners in the rewritten jar
                if (entries.containsKey(entryName)) {
                    throw new IOException("jar contains duplicate entry during synthetic embed: "
                            + entryName);
                }
                entries.put(entryName, data);
            }
            Set<String> referenced = new HashSet<>();
            Map<String, byte[]> ownClasses = new HashMap<>();
            for (var en : entries.entrySet()) {
                if (!en.getKey().endsWith(".class")) continue;
                referenced.addAll(referencedClasses(en.getValue()));
                if (!en.getKey().startsWith("META-INF/")) {
                    ownClasses.put(en.getKey().substring(0, en.getKey().length() - ".class".length()),
                            en.getValue());
                }
            }
            synthetics = CompiledHelpers.withHelpers(synthetics, referenced);
            referenced.retainAll(synthetics.keySet());
            if (referenced.isEmpty()) return 0;
            expandTransitively(referenced, synthetics, transformer.getClassRedirectsForHostCode());

            base = embeddedBase(uniqueKey);
            relocation = relocate(base, referenced, ownClasses, synthetics, linked);
            Map<String, String> rename = relocation.names();
            Remapper remapper = new SimpleRemapper(modClassRemapping(rename, transformer, ownClasses.keySet()));
            Set<String> forgeBranch = transformer.forgeBranchClasses();
            Remapper branchRemapper = forgeBranchRemapper(forgeBranch, remapper, rename, transformer, ownClasses.keySet());
            Remapper syntheticRemapper = memberAware(
                    new SimpleRemapper(syntheticRemapping(rename, transformer)), synthetics, transformer);

            // Calls and overrides crossing into a library that took another copy convert the value there.
            StandInAdapters adapters = adaptersFor(base, relocation, referenced, ownClasses, synthetics, linked);
            if (adapters != null) {
                for (var en : entries.entrySet()) {
                    if (StandInAdapters.mayBeMixinConfig(en.getKey())) adapters.readMixinConfig(en.getValue());
                }
            }
            java.util.LinkedHashMap<String, byte[]> out = new java.util.LinkedHashMap<>();
            for (var en : entries.entrySet()) {
                byte[] v = en.getValue();
                if (en.getKey().endsWith(".class")) {
                    if (adapters != null && !en.getKey().startsWith("META-INF/")) v = adapters.rewrite(v, ownClasses);
                    String className = en.getKey().substring(0, en.getKey().length() - ".class".length());
                    v = remap(v, forgeBranch.contains(className) ? branchRemapper : remapper);
                }
                out.put(en.getKey(), v);
            }
            byte[] links = linksFile(relocation, adapters, bundled);
            if (links != null) out.put(SyntheticLibraries.LINKS_ENTRY, links);
            if (adapters != null) {
                for (Map.Entry<String, byte[]> adapter : adapters.adapters().entrySet()) {
                    String adapterName = validateEntryName(adapter.getKey() + ".class", false);
                    if (out.containsKey(adapterName)) {
                        throw new IOException("synthetic output collides with an existing jar entry: " + adapterName);
                    }
                    out.put(adapterName, remap(adapter.getValue(), remapper));
                }
            }
            for (String n : relocation.local()) {
                if (out.size() >= MAX_ARCHIVE_ENTRIES) {
                    throw new IOException("synthetic output would exceed the jar entry limit");
                }
                String generatedName = validateEntryName(rename.get(n) + ".class", false);
                if (out.containsKey(generatedName)) {
                    throw new IOException("synthetic output collides with an existing jar entry: "
                            + generatedName);
                }
                out.put(generatedName, remap(synthetics.get(n), syntheticRemapper));
            }
            EmbeddedMixins.addTo(out, EmbeddedMixins.entries(base, relocation.local(), rename, tomls(entries), uniqueKey));
            JarSignatureSanitizer.sanitizeEntries(out);

            // write to a sibling temp + move: rewriting in place with a truncating stream
            // destroys the jar if anything throws mid-write (review finding)
            tmp = Files.createTempFile(targetJar.getParent(), "retromod-embed-", ".rmtmp");
            try {
                try (var zos = new java.util.zip.ZipOutputStream(Files.newOutputStream(tmp))) {
                    for (var en : out.entrySet()) {
                        String entryName = validateEntryName(en.getKey(),
                                en.getKey().endsWith("/"));
                        zos.putNextEntry(new java.util.zip.ZipEntry(entryName));
                        if (en.getValue() != null) {
                            zos.write(en.getValue());
                        } else {
                            try (var input = zip.getInputStream(zip.getEntry(en.getKey()))) {
                                total += ZipSecurity.copyBounded(input, zos, Math.max(0, maxTotal - total),
                                        entryName);
                            }
                        }
                        zos.closeEntry();
                    }
                }
            } catch (IOException | RuntimeException failed) {
                Files.deleteIfExists(tmp);
                throw failed;
            }
        }
        try {
            try (var ignored = new java.util.zip.ZipFile(tmp.toFile())) {
                // Opening the completed temporary file verifies its central directory before
                // it replaces the original mod.
            }
            moveReplacingAtomically(tmp, targetJar);
        } finally {
            Files.deleteIfExists(tmp);
        }
        relocation.log("jar '" + uniqueKey + "'", base);
        return relocation.local().size();
    }

    /** Whether the embed needs an entry's bytes: classes, mixin configs, the manifest and the tomls. */
    private static boolean keptInMemory(String entryName) throws IOException {
        return entryName.endsWith(".class") || StandInAdapters.mayBeMixinConfig(entryName)
                || JarSignatureSanitizer.isManifest(entryName) || EmbeddedMixins.isToml(entryName);
    }

    /** The tomls among a jar's entries held in memory. */
    private static Map<String, byte[]> tomls(Map<String, byte[]> entries) {
        Map<String, byte[]> tomls = new java.util.LinkedHashMap<>();
        for (String name : EmbeddedMixins.TOMLS) {
            if (entries.get(name) != null) tomls.put(name, entries.get(name));
        }
        return tomls;
    }

    /** The tomls of an extracted mod. */
    private static Map<String, byte[]> tomls(Path modDir) throws IOException {
        Map<String, byte[]> tomls = new java.util.LinkedHashMap<>();
        for (String name : EmbeddedMixins.TOMLS) {
            Path toml = ZipSecurity.safeResolve(modDir, name);
            if (Files.isRegularFile(toml, java.nio.file.LinkOption.NOFOLLOW_LINKS)) tomls.put(name, Files.readAllBytes(toml));
        }
        return tomls;
    }

    /**
     * Byte-array variant for nested JAR transforms. A failed result keeps {@code jarData} as its
     * payload so callers can restore a complete archive instead of returning transformed classes
     * with missing helper definitions.
     */
    public static ByteEmbeddingResult embedIntoJarBytes(byte[] jarData, String uniqueKey,
            RetromodTransformer transformer) {
        try {
            return embedIntoJarBytesChecked(jarData, uniqueKey, transformer,
                    ZipSecurity.DEFAULT_MAX_ENTRY_SIZE);
        } catch (Exception e) {
            LOGGER.warn("Synthetic embedding (nested JAR) skipped for '{}': {}",
                    uniqueKey, e.toString());
            return new ByteEmbeddingResult(jarData, 0, false);
        }
    }

    /**
     * Compatibility overload for callers that supply their own compressed-output limit.
     *
     * @return {@code jarData} itself when it names no class to embed
     */
    public static byte[] embedIntoJarBytes(byte[] jarData, String uniqueKey,
            RetromodTransformer transformer, long maxOutputBytes) throws IOException {
        return embedIntoJarBytesChecked(jarData, uniqueKey, transformer, maxOutputBytes)
                .jarBytes();
    }

    private static ByteEmbeddingResult embedIntoJarBytesChecked(byte[] jarData, String uniqueKey,
            RetromodTransformer transformer, long maxOutputBytes) throws IOException {
        if (jarData == null) throw new IOException("nested JAR bytes are null");
        if (transformer == null) throw new IOException("nested JAR transformer is null");
        if (maxOutputBytes <= 0) throw new IOException("nested JAR output limit must be positive");
        Map<String, byte[]> synthetics = transformer.getSyntheticClassesForHost();

        java.util.LinkedHashMap<String, byte[]> entries = new java.util.LinkedHashMap<>();
        Set<String> canonicalNames = new HashSet<>();
        long total = 0;
        try (var input = new java.util.zip.ZipInputStream(
                new java.io.ByteArrayInputStream(jarData))) {
            java.util.zip.ZipEntry entry;
            while ((entry = input.getNextEntry()) != null) {
                if (entries.size() >= MAX_ARCHIVE_ENTRIES) {
                    throw new IOException("nested JAR has too many entries during synthetic embed");
                }
                String name = validateEntryName(entry.getName(), entry.isDirectory());
                String canonicalName = ZipSecurity.canonicalEntryName(name);
                // A repeated folder entry carries no content, so it is skipped.
                if (!ZipSecurity.firstSighting(canonicalNames, canonicalName, entry.isDirectory(),
                        () -> "nested JAR contains duplicate normalized entry during synthetic embed: " + name)) {
                    continue;
                }
                byte[] data = entry.isDirectory() ? new byte[0]
                        : ZipSecurity.safeReadAllBytes(input);
                total += data.length;
                if (total > ZipSecurity.DEFAULT_MAX_TOTAL_SIZE) {
                    throw new IOException("nested JAR exceeds the synthetic embed size limit");
                }
                if (entries.putIfAbsent(name, data) != null) {
                    throw new IOException("nested JAR contains duplicate entry during synthetic embed: "
                            + name);
                }
            }
        }

        Set<String> referenced = new HashSet<>();
        Map<String, byte[]> ownClasses = new HashMap<>();
        for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
            if (entry.getKey().endsWith(".class")) {
                referenced.addAll(referencedClasses(entry.getValue()));
                if (!entry.getKey().startsWith("META-INF/")) {
                    ownClasses.put(entry.getKey().substring(0, entry.getKey().length() - ".class".length()), entry.getValue());
                }
            }
        }
        synthetics = CompiledHelpers.withHelpers(synthetics, referenced);
        referenced.retainAll(synthetics.keySet());
        if (referenced.isEmpty()) return new ByteEmbeddingResult(jarData, 0, true);
        expandTransitively(referenced, synthetics, transformer.getClassRedirectsForHostCode());

        String base = embeddedBase(uniqueKey);
        // A stand-in this jar hands to a jar it bundles takes that jar's copy; every other one is embedded here.
        Relocation relocation;
        byte[] links;
        try (BundledJars bundled = BundledJars.inEntries(entries)) {
            relocation = relocate(base, referenced, ownClasses, synthetics, bundled.under(SyntheticLibraries.NONE));
            links = linksFile(relocation, null, bundled);
        }
        Map<String, String> rename = relocation.names();
        Remapper remapper = new SimpleRemapper(modClassRemapping(rename, transformer, ownClasses.keySet()));
        Remapper syntheticRemapper = memberAware(
                new SimpleRemapper(syntheticRemapping(rename, transformer)), synthetics, transformer);
        java.util.LinkedHashMap<String, byte[]> outputEntries = new java.util.LinkedHashMap<>();
        for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
            byte[] data = entry.getValue();
            if (entry.getKey().endsWith(".class")) data = remap(data, remapper);
            outputEntries.put(entry.getKey(), data);
        }
        if (links != null) outputEntries.put(SyntheticLibraries.LINKS_ENTRY, links);
        for (String internalName : relocation.local()) {
            if (outputEntries.size() >= MAX_ARCHIVE_ENTRIES) {
                throw new IOException("synthetic output would exceed the nested JAR entry limit");
            }
            String generatedName = validateEntryName(rename.get(internalName) + ".class", false);
            if (outputEntries.containsKey(generatedName)) {
                throw new IOException("synthetic output collides with an existing nested JAR entry: "
                        + generatedName);
            }
            outputEntries.put(generatedName, remap(synthetics.get(internalName), syntheticRemapper));
        }
        EmbeddedMixins.addTo(outputEntries, EmbeddedMixins.entries(base, relocation.local(), rename, tomls(entries), uniqueKey));
        JarSignatureSanitizer.sanitizeEntries(outputEntries);

        BoundedMemoryOutput encoded = new BoundedMemoryOutput(maxOutputBytes, jarData.length);
        try (var output = new java.util.zip.ZipOutputStream(encoded)) {
            for (Map.Entry<String, byte[]> entry : outputEntries.entrySet()) {
                String name = validateEntryName(entry.getKey(), entry.getKey().endsWith("/"));
                output.putNextEntry(new java.util.zip.ZipEntry(name));
                output.write(entry.getValue());
                output.closeEntry();
            }
        }
        return new ByteEmbeddingResult(encoded.toByteArray(), relocation.local().size(), true);
    }

    /** Internal class names referenced by a class. */
    static Set<String> referencedClasses(byte[] classBytes) {
        Set<String> refs = new HashSet<>();
        try {
            new ClassReader(classBytes).accept(new ClassRemapper(
                    new ClassWriter(0),
                    new Remapper() {
                        @Override public String map(String internalName) {
                            refs.add(internalName);
                            return internalName;
                        }
                    }), ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
        } catch (Exception ignored) {
        }
        return refs;
    }

    /**
     * The class remapper, plus the host's member names when the host runs target SRG names.
     *
     * <p>Synthetics are written with Mojang member names. Forge 1.20 to 1.20.4 hosts run SRG
     * names, so a synthetic that called {@code CreativeModeTab.builder()} or overrode
     * {@code getIconItem} by its Mojang name failed there with {@code NoSuchMethodError} or never
     * overrode anything. Mod classes already carry target SRG names, so this applies to synthetic
     * bytes only. A method a synthetic declares is looked up through its supertypes, because that
     * is where an override's name is defined.
     */
    static Remapper memberAware(Remapper classes, Map<String, byte[]> synthetics,
            RetromodTransformer transformer) {
        if (!transformer.hasTargetSrgMappings()) return classes;
        return new Remapper() {
            @Override
            public String map(String internalName) {
                return classes.map(internalName);
            }

            @Override
            public String mapMethodName(String owner, String name, String descriptor) {
                if (name.startsWith("<")) return name;
                for (String type : ownerAndSupertypes(owner, synthetics)) {
                    String mapped = transformer.remapQualifiedMethodName(type, name, descriptor);
                    if (!mapped.equals(name)) return mapped;
                }
                return name;
            }

            @Override
            public String mapFieldName(String owner, String name, String descriptor) {
                for (String type : ownerAndSupertypes(owner, synthetics)) {
                    String mapped = transformer.remapQualifiedFieldName(type, name, descriptor);
                    if (!mapped.equals(name)) return mapped;
                }
                return name;
            }
        };
    }

    /** The owner, then, for a synthetic, its supertypes up to the first host class. */
    private static List<String> ownerAndSupertypes(String owner, Map<String, byte[]> synthetics) {
        List<String> types = new java.util.ArrayList<>();
        java.util.ArrayDeque<String> pending = new java.util.ArrayDeque<>(List.of(owner));
        while (!pending.isEmpty() && types.size() < 16) {
            String type = pending.poll();
            if (types.contains(type)) continue;
            types.add(type);
            byte[] synthetic = synthetics.get(type);
            if (synthetic == null) continue;
            ClassReader reader = new ClassReader(synthetic);
            if (reader.getSuperName() != null) pending.add(reader.getSuperName());
            pending.addAll(Arrays.asList(reader.getInterfaces()));
        }
        return types;
    }

    private static byte[] remap(byte[] classBytes, Remapper remapper) {
        ClassReader cr = new ClassReader(classBytes);
        ClassWriter cw = new ClassWriter(0); // pure rename, no frame/maxs recomputation
        cr.accept(new ClassRemapper(new DuplicateMemberFilter(cw), remapper), 0);
        return cw.toByteArray();
    }

    /**
     * Keeps the first of two members that a rename gave the same name and descriptor, or of two
     * interfaces it gave the same name, such as a stand-in method spelled both by its readable name
     * and by the SRG name the host maps to it. Two would fail the class with
     * {@code ClassFormatError: Duplicate method} or {@code Duplicate interface name}.
     */
    private static final class DuplicateMemberFilter extends org.objectweb.asm.ClassVisitor {
        private final Set<String> seen = new java.util.HashSet<>();

        DuplicateMemberFilter(org.objectweb.asm.ClassVisitor next) {
            super(org.objectweb.asm.Opcodes.ASM9, next);
        }

        @Override
        public void visit(int version, int access, String name, String signature, String superName,
                String[] interfaces) {
            // Two moves onto one interface repeat it in the header, which the JVM rejects.
            String[] distinct = interfaces == null ? null
                    : Arrays.stream(interfaces).distinct().toArray(String[]::new);
            super.visit(version, access, name, signature, superName, distinct);
        }

        @Override
        public org.objectweb.asm.MethodVisitor visitMethod(int access, String name, String descriptor,
                String signature, String[] exceptions) {
            if (!seen.add("m " + name + descriptor)) {
                LOGGER.debug("Dropped a duplicate method {}{} after renaming a stand-in", name, descriptor);
                return null;
            }
            return super.visitMethod(access, name, descriptor, signature, exceptions);
        }

        @Override
        public org.objectweb.asm.FieldVisitor visitField(int access, String name, String descriptor,
                String signature, Object value) {
            if (!seen.add("f " + name + descriptor)) {
                LOGGER.debug("Dropped a duplicate field {} {} after renaming a stand-in", name, descriptor);
                return null;
            }
            return super.visitField(access, name, descriptor, signature, value);
        }
    }

    /**
     * Where each referenced stand-in goes: the copy in a library the mod builds on, when the
     * stand-in crosses into that library, otherwise this mod's own package.
     */
    private record Relocation(Map<String, String> names, Set<String> local,
            Map<String, String> borrowed) {
        void log(String target, String base) {
            if (!local.isEmpty()) {
                LOGGER.debug(RetromodLog.DETAIL, "Embedded {} referenced synthetic class(es) into {} under {}",
                        local.size(), target, base);
            }
            if (!borrowed.isEmpty()) {
                LOGGER.debug(RetromodLog.DETAIL, "{} reuses {} synthetic class(es) from the libraries it builds on",
                        target, borrowed.size());
            }
        }
    }

    /** The link list naming the copies a jar takes from other jars and from the jars it bundles, or null for none. */
    private static byte[] linksFile(Relocation relocation, StandInAdapters adapters, BundledJars bundled) {
        Map<String, String> borrowed = bundled.outside(relocation.borrowed());
        Set<String> crossed = adapters == null ? Set.of() : bundled.outside(adapters.crossed());
        // A bundled jar's copy travels inside this jar, so a cache never finds it missing; an addon can take it too.
        Set<String> inside = bundled.inside(relocation.borrowed());
        if (borrowed.isEmpty() && crossed.isEmpty() && inside.isEmpty()) return null;
        return SyntheticLibraries.linksFile(borrowed, crossed, inside);
    }

    /** The adapter plan for libraries this jar hands a stand-in to that took another copy, or null if none did. */
    private static StandInAdapters adaptersFor(String base, Relocation relocation, Set<String> referenced,
            Map<String, byte[]> ownClasses, Map<String, byte[]> synthetics, SyntheticLibraries libraries) {
        if (libraries == null || libraries.isEmpty() || ownClasses.isEmpty()) return null;
        List<SyntheticLibraries.OtherCopy> others =
                libraries.otherCopies(ownClasses, referenced, relocation.names());
        if (others.isEmpty()) return null;
        return StandInAdapters.plan(base, others, synthetics, relocation.names(), libraries);
    }

    /** Hands the extracted mod's mixin configs to the adapters, which then add no bridges to mixin classes. */
    private static void readMixinConfigs(Path modDir, StandInAdapters adapters) throws IOException {
        List<Path> configs;
        try (var files = Files.walk(modDir)) {
            configs = files.filter(file -> Files.isRegularFile(file, java.nio.file.LinkOption.NOFOLLOW_LINKS))
                    .filter(file -> StandInAdapters.mayBeMixinConfig(
                            modDir.relativize(file).toString().replace('\\', '/')))
                    .toList();
        }
        for (Path config : configs) {
            // A config larger than any real one is not read at all.
            if (Files.size(config) <= StandInAdapters.MAX_MIXIN_CONFIG) {
                adapters.readMixinConfig(Files.readAllBytes(config));
            }
        }
    }

    private static Relocation relocate(String base, Set<String> referenced,
            Map<String, byte[]> ownClasses, Map<String, byte[]> synthetics,
            SyntheticLibraries libraries) throws IOException {
        Map<String, String> borrowed = libraries == null ? Map.of()
                : libraries.borrowable(ownClasses, referenced, synthetics::get);
        Set<String> local = new HashSet<>(referenced);
        local.removeAll(borrowed.keySet());
        Map<String, String> names = relocationMap(base, local);
        names.putAll(borrowed);
        return new Relocation(names, local, borrowed);
    }

    private static Map<String, String> relocationMap(String base, Set<String> referenced)
            throws IOException {
        Map<String, String> rename = new HashMap<>();
        for (String internalName : referenced) {
            ZipSecurity.safeEntryName(internalName + ".class");
            rename.put(internalName, base + internalName);
        }
        return rename;
    }

    private static String validateEntryName(String entryName, boolean directory)
            throws IOException {
        String name = ZipSecurity.safeEntryName(entryName);
        if (name.indexOf('\\') >= 0 || name.indexOf('\0') >= 0) {
            throw new IOException("jar contains an unsafe entry name: " + entryName);
        }
        String withoutDirectorySlash = directory && name.endsWith("/")
                ? name.substring(0, name.length() - 1)
                : name;
        for (String part : withoutDirectorySlash.split("/", -1)) {
            if (part.isEmpty() || part.equals(".")) {
                throw new IOException("jar contains an unsafe entry name: " + entryName);
            }
        }
        return name;
    }

    private static void moveReplacingAtomically(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** Stable per-mod package root used by embedded compatibility classes. */
    public static String embeddedBase(String uniqueKey) {
        return PREFIX + sanitize(uniqueKey) + "_" + shortDigest(uniqueKey) + "/";
    }

    /** A jar name / mod id reduced to the readable part of a package-legal segment. */
    private static String sanitize(String key) {
        if (key == null) return "mod";
        String s = key.replaceAll("\\.jar$", "").replaceAll("[^A-Za-z0-9_]", "_");
        if (s.length() > 96) s = s.substring(0, 96);
        if (s.isEmpty()) return "mod";
        // A package segment must be a Java identifier, and JPMS rejects the whole module when one
        // starts with a digit, as a jar named "1.20.1 ModName.jar" produced.
        return Character.isDigit(s.charAt(0)) ? "m" + s : s;
    }

    private static String shortDigest(String rawKey) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((rawKey == null ? "" : rawKey).getBytes(StandardCharsets.UTF_8));
            StringBuilder value = new StringBuilder(12);
            for (int i = 0; i < 6; i++) value.append(String.format("%02x", digest[i]));
            return value.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    /** Bounds the compressed nested archive while it is rebuilt in memory. */
    private static final class BoundedMemoryOutput extends OutputStream {
        private static final int MAX_INITIAL_CAPACITY = 1024 * 1024;

        private final java.io.ByteArrayOutputStream output;
        private final long maxBytes;
        private long written;

        private BoundedMemoryOutput(long maxBytes, int expectedBytes) {
            if (maxBytes <= 0) throw new IllegalArgumentException("output limit must be positive");
            this.maxBytes = maxBytes;
            int initialCapacity = Math.max(32,
                    Math.min(Math.max(expectedBytes, 0), MAX_INITIAL_CAPACITY));
            this.output = new java.io.ByteArrayOutputStream(initialCapacity);
        }

        @Override
        public void write(int value) throws IOException {
            reserve(1);
            output.write(value);
        }

        @Override
        public void write(byte[] bytes, int offset, int length) throws IOException {
            java.util.Objects.checkFromIndexSize(offset, length, bytes.length);
            reserve(length);
            output.write(bytes, offset, length);
        }

        private void reserve(long bytes) throws IOException {
            if (bytes > maxBytes - written) {
                throw new IOException("rewritten nested JAR exceeds " + maxBytes + " bytes");
            }
            written += bytes;
        }

        private byte[] toByteArray() {
            return output.toByteArray();
        }
    }
}
