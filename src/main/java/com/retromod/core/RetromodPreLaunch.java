/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. MIT License.
 */
package com.retromod.core;

import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.api.EnvType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.retromod.util.ArchivePublication;
import com.retromod.util.JsonSecurity;
import com.retromod.util.RetromodLog;
import com.retromod.util.ZipSecurity;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.ArrayList;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;
import java.util.regex.*;

/**
 * Fabric pre-launch entry point. Runs before Fabric scans mods/, so transformed
 * mods only appear on the next launch (hence the restart prompt).
 *
 * <p>Old mods go in either {@code .minecraft/retromod-input/} (primary) or
 * {@code .minecraft/mods/retromod-input/}; a guide in mods/ points users to them.
 */
public class RetromodPreLaunch implements PreLaunchEntrypoint {
    
    private static final Logger LOGGER = LoggerFactory.getLogger("Retromod");
    
    private static final String PRIMARY_INPUT = "retromod-input";
    private static final String SECONDARY_INPUT = "mods/retromod-input";
    private static final String PROCESSED_SUFFIX = "/processed";
    private static final long MAX_METADATA_SIZE = 2L * 1024 * 1024;

    // CurseForge-export folder (#78): loader-ready jars (Retromod + already-transformed
    // mods shipped as CF pack overrides), not raw old mods. NeoForge loads it in-place
    // via RetromodModLocator; Fabric has no locator SPI, so we drain it into mods/.
    private static final String CF_EXPORT_FOLDER = "mods/Retromod";

    private static int totalTransformed = 0;
    private static List<String> transformedMods = new ArrayList<>();
    // The jars this launch put in mods/, which Fabric scanned before they existed.
    private static final List<Path> preparedJars = new ArrayList<>();

    /** Whether mods were transformed this launch (for the in-game restart screen). */
    public static boolean hasPendingRestart() {
        return totalTransformed > 0;
    }

    /** Filenames of mods transformed this launch. */
    public static List<String> getTransformedMods() {
        return List.copyOf(transformedMods);
    }

    /** Number of mods transformed this launch. */
    public static int getTotalTransformed() {
        return totalTransformed;
    }
    
    @Override
    public void onPreLaunch() {
        LOGGER.info("Starting Retromod {} on Fabric for Minecraft {}", RetromodVersion.RETROMOD_VERSION,
                getMinecraftVersion());
        RetromodVersion.logPresenceBanner(LOGGER);

        // Fabric already knows the logical side here. Publish it before any generic
        // environment helper probes class resources during pre-launch.
        boolean client = FabricLoader.getInstance().getEnvironmentType() == EnvType.CLIENT;
        EnvironmentDetector.setLoaderEnvironment(client);
        
        // Retromod runs on the loader's ASM. Fabric Loader before 0.16.14 and Quilt Loader before 0.29
        // ship one that cannot read Java 25 class files, so stop here instead of failing partway.
        String asmProblem = HostAsmSupport.problem(RetromodPreLaunch.class.getClassLoader(), getMinecraftVersion());
        if (asmProblem != null) {
            LOGGER.error("{} Retromod translated no mods this launch. Fabric Loader 0.16.14 and Quilt Loader 0.29.0 "
                    + "ship ASM 9.8, which reads Java 25 class files.", asmProblem);
            return;
        }

        try {
            Path gameDir = FabricLoader.getInstance().getGameDir();
            if (gameDir == null) {
                LOGGER.warn("Could not determine game directory, using current directory");
                gameDir = Path.of(".");
            }
            // Stage transforms in the game folder, not a temp folder a launcher sandbox may limit.
            com.retromod.inplace.WorkFolder.useGameFolder(gameDir);
            // Fabric pre-launch transforms run before the normal mod initializer. Create the
            // default here so first-launch verification and every other config default apply.
            RetromodConfig.ensureDefaultConfig();
            // Approvals of jars over 25 GB live in this game's config.
            ArchiveAdmission.useGameDirectory(gameDir);
            String targetVersion = getMinecraftVersion();

            LOGGER.debug(RetromodLog.DETAIL, "Target Minecraft version: {}", targetVersion);

            // Publish the host before shims register: the API bridges gate on
            // RetromodVersion.isUnobfuscatedTarget(TARGET_MC_VERSION), which would
            // otherwise still hold its compile-time default during prelaunch (#9).
            RetromodVersion.TARGET_MC_VERSION = targetVersion;

            // Decided once per launch; it gates the loader API runtime on every path below.
            com.retromod.loaderapi.LoaderApiRuntime.configureForGame(gameDir, "fabric", targetVersion);

            boolean hostFabricApiLoaded = hasLoadedFabricApi();

            // Register shims before transforming so redirects are available. Pass the
            // host so 26.1-only transforms aren't applied to pre-26.1 hosts, where the
            // Fabric runtime still uses intermediary names (#21).
            registerShimsForTransform(targetVersion);

            // Auto-fix redirects mined from a prior launch's crash logs. Loaded after
            // shims (so shim redirects win) but before transformation (so they apply).
            try {
                AutoFixEngine autoFixEngine = new AutoFixEngine();
                int savedFixes = autoFixEngine.loadAndApplySavedFixes(
                    RetromodTransformer.getInstance());
                if (savedFixes > 0) {
                    LOGGER.debug(RetromodLog.DETAIL, "AutoFix: loaded {} saved fix(es) from previous launch", savedFixes);
                }
            } catch (Exception e) {
                LOGGER.debug("Could not load auto-fix saved fixes: {}", e.getMessage());
            }

            // The loader API runtime registers last and owns its keys from here on.
            com.retromod.loaderapi.LoaderApiRuntime.prepare(RetromodTransformer.getInstance(),
                    new com.retromod.loaderapi.LoaderApiContext("fabric", targetVersion,
                            com.retromod.loaderapi.LoaderApiContext.TransformPath.FABRIC_PRELAUNCH,
                            null));

            createFoldersAndGuides(gameDir);
            // Jars an earlier launch held for Hotwire and never installed, after a crash, go into mods/ now.
            List<Path> leftovers = HotwireHold.release(gameDir);
            preparedJars.addAll(leftovers);

            // On a 26.2+ client, prefer the still-present OpenGL backend so translated
            // old mods keep rendering (26.2 made Vulkan the default). No-op below 26.2,
            // on a server, or when the user picked a backend.
            try {
                GraphicsBackendCompat.ensureOpenGlForOldMods(gameDir, targetVersion);
            } catch (Exception e) {
                LOGGER.debug("Graphics backend preference skipped: {}", e.getMessage());
            }

            int fromPrimary = transformModsFromFolder(
                gameDir.resolve(PRIMARY_INPUT),
                gameDir.resolve(PRIMARY_INPUT + PROCESSED_SUFFIX),
                gameDir.resolve("mods"),
                targetVersion,
                hostFabricApiLoaded
            );
            
            int fromSecondary = transformModsFromFolder(
                gameDir.resolve(SECONDARY_INPUT),
                gameDir.resolve(SECONDARY_INPUT + PROCESSED_SUFFIX),
                gameDir.resolve("mods"),
                targetVersion,
                hostFabricApiLoaded
            );

            // Drain the CF-export folder into mods/. Skip when -Dfabric.addMods already
            // points here: Fabric loaded those jars in-place this launch, so moving them
            // would double-handle loaded files.
            int fromCfFolder;
            Path cfFolder = gameDir.resolve(CF_EXPORT_FOLDER);
            if (fabricAddModsCovers(gameDir, cfFolder)) {
                LOGGER.debug(RetromodLog.DETAIL, "mods/Retromod/ is on -Dfabric.addMods - Fabric loaded it in-place "
                    + "this launch; skipping drain (#78 option 2, no restart needed)");
                fromCfFolder = 0;
            } else {
                fromCfFolder = drainReadyModsFolder(cfFolder, gameDir.resolve("mods"));
            }

            int retranslated = retranslateForLoaderApiSetting(gameDir, targetVersion);
            // Fabric already loaded those jars, so their rebuilt copies go in when the game exits.
            FabricTranslationIdentity.installScheduledOnExit();

            totalTransformed = fromPrimary + fromSecondary + fromCfFolder + retranslated + leftovers.size();

            if (totalTransformed > 0) {
                showRestartMessage();
                // A rebuilt jar replaces a loaded one only when the game exits, so none can load now.
                List<Path> loadable = retranslated == 0 ? List.copyOf(preparedJars) : List.of();
                // With Hotwire installed they wait outside mods/, so Hotwire can add them to this game.
                if (!loadable.isEmpty() && FabricLoader.getInstance().isModLoaded("hotwire")) {
                    loadable = HotwireHold.hold(gameDir, loadable);
                }
                com.retromod.gui.RestartPrompt.markPending(totalTransformed, loadable);
            }

            LOGGER.debug(RetromodLog.DETAIL, "Retromod finished its Fabric pre-launch work");
            
        } catch (Exception e) {
            // Nothing else reports this failure, so the log carries its type and stack trace.
            LOGGER.error("Retromod pre-launch error: {}", e.toString(), e);
        }
    }
    
    // Version math lives on the loader-agnostic RetromodVersion so the NeoForge/Forge
    // entry points can use it without pulling in this Fabric class (#40). These
    // delegates keep the Fabric call sites and tests pointing here.

    static boolean isUnobfuscatedTarget(String hostVersion) {
        return RetromodVersion.isUnobfuscatedTarget(hostVersion);
    }

    static boolean mcVersionExceeds(String a, String b) {
        return RetromodVersion.mcVersionExceeds(a, b);
    }

    static int compareMcVersions(String a, String b) {
        return RetromodVersion.compareMcVersions(a, b);
    }

    /** Registers every version shim and polyfill so the transformer has its redirects before mods are transformed. */
    static void registerShimsForTransform(String hostVersion) {
        GameRegistration.registerFabric(hostVersion);
    }

    /**
     * Translates jars in {@code mods/} again when the loader API runtime identity they were built
     * with differs from this launch's, or when a library mod they require arrived in {@code mods/}
     * after they were translated without it. The rebuilt copies wait in {@code retromod-input/pending/}
     * until the game exits. With the runtime off and no jar built with it or missing a library,
     * this only reads manifests and link files.
     */
    static int retranslateForLoaderApiSetting(Path gameDir, String targetVersion) {
        String expected = com.retromod.loaderapi.LoaderApiRuntime
                .translationIdentity("fabric", targetVersion);
        List<Path> processed = List.of(gameDir.resolve(PRIMARY_INPUT + PROCESSED_SUFFIX),
                gameDir.resolve(SECONDARY_INPUT + PROCESSED_SUFFIX));
        Path mods = gameDir.resolve("mods");
        // A rebuild links against mods/ as a first translation does; the folder is read only when a jar needs it.
        SyntheticLibraries[] folder = new SyntheticLibraries[1];
        java.util.function.Supplier<SyntheticLibraries> libraries = () -> {
            if (folder[0] == null) folder[0] = SyntheticLibraries.ofFolder(mods);
            return folder[0];
        };
        List<String> rebuilt = FabricTranslationIdentity.retranslateMismatched(
                mods, gameDir.resolve(FabricTranslationIdentity.PENDING_FOLDER), processed, expected,
                jar -> !SyntheticLibraries.unreadLibraries(jar).isEmpty() && libraries.get().requiredLibraryArrived(jar),
                (original, outputDir) -> QuiltModTransformer.isQuiltMod(original)
                        ? new QuiltModTransformer(targetVersion).transformMod(original, outputDir, libraries.get())
                        : new FabricModTransformer(targetVersion).transformMod(original, outputDir, libraries.get()));
        transformedMods.addAll(rebuilt);
        return rebuilt.size();
    }

    private String getMinecraftVersion() {
        try {
            return FabricLoader.getInstance()
                .getModContainer("minecraft")
                .map(c -> c.getMetadata().getVersion().getFriendlyString())
                .orElse("26.1");
        } catch (Exception e) {
            return "26.1";
        }
    }
    
    private void createFoldersAndGuides(Path gameDir) {
        try {
            Path primaryInput = gameDir.resolve(PRIMARY_INPUT);
            Path primaryProcessed = gameDir.resolve(PRIMARY_INPUT + PROCESSED_SUFFIX);
            Files.createDirectories(primaryInput);
            Files.createDirectories(primaryProcessed);

            Path secondaryInput = gameDir.resolve(SECONDARY_INPUT);
            Path secondaryProcessed = gameDir.resolve(SECONDARY_INPUT + PROCESSED_SUFFIX);
            Files.createDirectories(secondaryInput);
            Files.createDirectories(secondaryProcessed);

            createPrimaryReadme(primaryInput);
            createSecondaryReadme(secondaryInput);

            Path cfFolder = gameDir.resolve(CF_EXPORT_FOLDER);
            Files.createDirectories(cfFolder);
            createCfExportReadme(cfFolder);

            // guide in mods/ points users at the input folders
            createModsFolderGuide(gameDir.resolve("mods"));

            LOGGER.debug(RetromodLog.DETAIL, "Created retromod-input/ folders");
            
        } catch (Exception e) {
            LOGGER.error("Could not create folders: {}", e.getMessage());
        }
    }
    
    private void createPrimaryReadme(Path folder) {
        writeReadmeIfMissing(folder, inputFolderReadme());
    }

    private void createSecondaryReadme(Path folder) {
        writeReadmeIfMissing(folder, inputFolderReadme());
    }

    private String inputFolderReadme() {
        return """
            Retromod input folder

            Put old mod jars directly in this folder, then start Minecraft.
            Retromod will update them and ask you to restart so Fabric can load
            the new jars.

            Updated jars go to mods/. Originals are kept in processed/.
            Do not put new mods inside processed/, because Retromod skips it.

            You can use either of these input folders:
              retromod-input/
              mods/retromod-input/
            """;
    }

    private void writeReadmeIfMissing(Path folder, String content) {
        try {
            Path readme = folder.resolve("README.txt");
            if (!Files.exists(readme)) {
                Files.writeString(readme, content);
            }
        } catch (Exception e) {
            LOGGER.debug("Could not write {}: {}", folder.resolve("README.txt"), e.getMessage());
        }
    }
    
    private void createModsFolderGuide(Path modsFolder) {
        try {
            Path guide = modsFolder.resolve("!RETROMOD-READ-ME-FIRST!.txt");

            // Refresh this file so installation instructions stay current.
            Files.writeString(guide, """
                Retromod on Fabric

                Keep Retromod and mods made for this Minecraft version here.

                Put older mods directly in one of these folders instead:
                  ../retromod-input/
                  retromod-input/

                Start Minecraft after adding them, then restart when Retromod asks.
                Fabric scans mods before Retromod runs, so the updated jars can only
                load on the next launch.

                Retromod keeps the originals in retromod-input/processed/.

                Help: https://github.com/Bownlux/Retromod/issues
                """);
            
        } catch (Exception e) {
            LOGGER.debug("Could not create guide file: {}", e.getMessage());
        }
    }
    
    /** Transform all mods from one input folder. */
    int transformModsFromFolder(Path inputFolder, Path processedFolder,
                                Path outputFolder, String targetVersion,
                                boolean hostFabricApiLoaded) {
        if (!Files.exists(inputFolder)) {
            return 0;
        }

        // reject symlinked dirs (symlink-attack guard)
        try {
            ZipSecurity.validateNotSymlink(inputFolder);
            ZipSecurity.validateNotSymlink(outputFolder);
        } catch (java.io.IOException e) {
            LOGGER.error("Security check failed: {}", e.getMessage());
            return 0;
        }

        int count = 0;

        try {
            List<Path> modsToTransform;
            try (var stream = Files.list(inputFolder)) {
                modsToTransform = stream
                    .filter(p -> p.toString().toLowerCase().endsWith(".jar"))
                    .filter(p -> Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS))
                    .toList();
            }

            if (modsToTransform.isEmpty()) {
                return 0;
            }

            LOGGER.debug(RetromodLog.DETAIL, "Found {} mod(s) in {}", modsToTransform.size(), inputFolder.getFileName());

            Files.createDirectories(processedFolder);
            Files.createDirectories(outputFolder);
            ZipSecurity.validateNotSymlink(processedFolder);
            ZipSecurity.validateNotSymlink(outputFolder);

            FabricModTransformer transformer = null;
            QuiltModTransformer quiltTransformer = null;
            // A library goes first, so the addons built on it can reuse its stand-in classes.
            SyntheticLibraries libraries = SyntheticLibraries.ofFolder(outputFolder);

            for (Path modJar : SyntheticLibraries.librariesFirst(modsToTransform, jar -> jar)) {
                try {
                    String fileName = modJar.getFileName().toString();

                    if (isFabricApiJar(modJar)) {
                        if (!hostFabricApiLoaded) {
                            LOGGER.warn("Keeping {} in {}. Retromod does not translate Fabric API itself. "
                                    + "Install Fabric API for Minecraft {} in mods/, then retry the other mods.",
                                    fileName, inputFolder.getFileName(), targetVersion);
                            continue;
                        }

                        Files.move(modJar, processedFolder.resolve(fileName),
                                StandardCopyOption.REPLACE_EXISTING);
                        LOGGER.info("Archived staged Fabric API {} in processed/. The host already loaded "
                                + "its Fabric API, so Retromod did not create a duplicate copy.", fileName);
                        continue;
                    }

                    List<String> declaredRanges = extractModMinecraftRanges(modJar);

                    LOGGER.debug(RetromodLog.DETAIL, "Checking {} (source {}, target {})", fileName,
                        declaredRanges.isEmpty() ? "unknown" : String.join(", ", declaredRanges),
                        targetVersion);

                    // The scan only writes what it found to the debug log. Staged mods are
                    // transformed unless they already target the host exactly.
                    new com.retromod.gui.ModComplexityAnalyzer().analyze(modJar);

                    // No Minecraft constraint, or one like "*", says nothing about age, so the jar's own classes
                    // decide (Essential), as the CLI does for a source version it cannot read.
                    boolean needsTransform = UnversionedJarEvidence.datesNothing(declaredRanges)
                        ? !UnversionedJarEvidence.isBuiltForHost(modJar, targetVersion)
                        : declaredRanges.stream().noneMatch(range -> isExactVersionMatch(range, targetVersion));
                    boolean quiltMod = QuiltModTransformer.isQuiltMod(modJar);
                    boolean completed = false;
                    Path output = null;

                    // A current Fabric or Quilt jar is copied byte for byte, nested jars included.
                    if (!needsTransform) {
                        LOGGER.info("{} already targets Minecraft {}; copying it unchanged",
                            fileName, targetVersion);
                        output = outputFolder.resolve(fileName);
                        FabricModTransformer.copyArchiveReplacingAtomically(modJar, output);
                        completed = true;
                    } else if (quiltMod) {
                        if (quiltTransformer == null) {
                            quiltTransformer = new QuiltModTransformer(targetVersion);
                        }
                        boolean optedOut = com.retromod.util.OptOutCheck.isOptedOut(modJar);
                        Path transformed = quiltTransformer.transformMod(modJar, outputFolder, libraries);
                        if (transformed != null) {
                            libraries.add(transformed);
                            if (!optedOut) {
                                LOGGER.info("Updated {} as {}", fileName,
                                    transformed.getFileName());
                                transformedMods.add(fileName);
                            }
                            output = transformed;
                            completed = true;
                        }
                    } else {
                        if (transformer == null) {
                            transformer = new FabricModTransformer(targetVersion);
                        }
                        Path transformed = transformer.transformMod(modJar, outputFolder, libraries);
                        if (transformed != null) {
                            libraries.add(transformed);
                            LOGGER.info("Updated {} as {}", fileName, transformed.getFileName());
                            transformedMods.add(fileName);
                            output = transformed;
                            completed = true;
                        } else {
                            LOGGER.warn("Retromod could not update {}", fileName);
                        }
                    }

                    if (!completed) {
                        LOGGER.warn("Keeping {} in {} so it can be retried",
                                fileName, inputFolder.getFileName());
                        continue;
                    }
                    
                    // move original to processed
                    Path processedPath = processedFolder.resolve(fileName);
                    Files.move(modJar, processedPath, StandardCopyOption.REPLACE_EXISTING);

                    preparedJars.add(output);
                    count++;

                } catch (ArchiveAdmission.HeldException held) {
                    // The decision logged what the player can do; the jar stays in the input folder.
                    LOGGER.debug("Kept {} in {}: {}", modJar.getFileName(), inputFolder.getFileName(),
                            held.getMessage());
                } catch (Exception e) {
                    // A transform failure logged its trace already, and a file error needs only its type.
                    LOGGER.error("Failed to process {}: {}", modJar.getFileName(), e.toString());
                }
            }
            
        } catch (Exception e) {
            LOGGER.error("Error scanning {}: {}", inputFolder, e.getMessage());
        }

        return count;
    }

    private boolean hasLoadedFabricApi() {
        try {
            FabricLoader loader = FabricLoader.getInstance();
            return loader.getModContainer("fabric-api").isPresent()
                    || loader.getModContainer("fabric").isPresent();
        } catch (Exception e) {
            LOGGER.debug("Could not determine whether Fabric API is loaded: {}", e.getMessage());
            return false;
        }
    }

    /** True when the top-level staged jar identifies itself as Fabric API. */
    static boolean isFabricApiJar(Path jarPath) {
        try {
            validateArchiveInput(jarPath);
            try (JarFile jar = new JarFile(jarPath.toFile())) {
                ZipEntry entry = jar.getEntry("fabric.mod.json");
                if (entry == null) {
                    return false;
                }
                String content;
                try (InputStream input = jar.getInputStream(entry)) {
                    content = JsonSecurity.readUtf8(input, MAX_METADATA_SIZE,
                            JsonSecurity.DEFAULT_MAX_DEPTH, "fabric.mod.json");
                }
                com.google.gson.JsonObject metadata = com.google.gson.JsonParser.parseString(content)
                        .getAsJsonObject();
                if (metadata.has("id") && isFabricApiId(metadata.get("id").getAsString())) {
                    return true;
                }
            }
        } catch (Exception e) {
            LOGGER.debug("Could not identify staged mod {}: {}", jarPath.getFileName(), e.getMessage());
        }
        return false;
    }

    private static boolean isFabricApiId(String id) {
        return "fabric-api".equals(id) || "fabric".equals(id);
    }

    /**
     * Drain the CurseForge-export folder (mods/Retromod/) into mods/ (#78, Fabric).
     *
     * <p>The Fabric counterpart to NeoForge's {@code RetromodModLocator}. NeoForge
     * loads mods/Retromod/ in-place through a loader SPI; Fabric has none and
     * {@code PreLaunch} runs after mod discovery, so we move these jars into mods/
     * and let the next launch scan them (hence the one-time restart).
     *
     * <p>Unlike {@link #transformModsFromFolder}, jars here are already loader-ready
     * (Retromod itself, or mods pre-built for this MC via {@code retromod batch}),
     * so they're moved verbatim, never re-transformed.
     *
     * @return number of jars moved (a non-zero count arms the restart prompt)
     */
    static int drainReadyModsFolder(Path folder, Path modsFolder) {
        if (!Files.isDirectory(folder)) {
            return 0;
        }
        // reject symlinked dirs (symlink-attack guard), same as the input folders
        try {
            ZipSecurity.validateNotSymlink(folder);
            ZipSecurity.validateNotSymlink(modsFolder);
        } catch (java.io.IOException e) {
            LOGGER.error("Security check failed for {}: {}", folder, e.getMessage());
            return 0;
        }

        List<Path> jars;
        try (var stream = Files.list(folder)) {
            jars = stream
                .filter(p -> p.toString().toLowerCase().endsWith(".jar"))
                .filter(p -> Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS))
                .sorted()
                .toList();
        } catch (Exception e) {
            LOGGER.error("Could not list {}: {}", folder, e.getMessage());
            return 0;
        }
        if (jars.isEmpty()) {
            return 0;
        }

        LOGGER.info("Found {} ready jar(s) in mods/Retromod/ - moving into mods/ (CF-export folder, #78)",
            jars.size());
        LOGGER.debug(RetromodLog.DETAIL, "  (tip: launch with -Dfabric.addMods=<gamedir>/mods/Retromod to load them "
            + "in-place and skip this restart)");

        int moved = 0;
        for (Path jar : jars) {
            String name = jar.getFileName().toString();
            try {
                ArchivePublication.moveReplacing(jar, modsFolder.resolve(name));
                transformedMods.add(name);
                preparedJars.add(modsFolder.resolve(name));
                moved++;
                LOGGER.info("  moved {} → mods/", name);
            } catch (Exception e) {
                LOGGER.error("  could not move {}: {}", name, e.getMessage());
            }
        }
        return moved;
    }

    /**
     * True if the JVM was launched with {@code -Dfabric.addMods} pointing at
     * {@code folder}. Fabric already discovered those jars in-place this launch,
     * so {@link #drainReadyModsFolder} must not also move them.
     *
     * <p>{@code fabric.addMods} is a {@link java.io.File#pathSeparator}-separated
     * list of paths; entries may be relative (resolved against the game dir).
     */
    static boolean fabricAddModsCovers(Path gameDir, Path folder) {
        String prop = System.getProperty("fabric.addMods");
        if (prop == null || prop.isBlank()) {
            return false;
        }
        Path target;
        try {
            target = folder.toAbsolutePath().normalize();
        } catch (Exception e) {
            return false;
        }
        for (String entry : prop.split(java.io.File.pathSeparator)) {
            if (entry.isBlank()) {
                continue;
            }
            try {
                Path p = Path.of(entry.trim());
                if (!p.isAbsolute()) {
                    p = gameDir.resolve(p);
                }
                if (p.toAbsolutePath().normalize().equals(target)) {
                    return true;
                }
            } catch (Exception ignored) {
                // malformed entry, ignore
            }
        }
        return false;
    }

    /** Explains which jars belong in the CurseForge export folder. */
    private void createCfExportReadme(Path folder) {
        writeReadmeIfMissing(folder, """
            Retromod CurseForge export folder

            This folder is for Retromod and jars that are already ready for the
            current Minecraft version. CurseForge includes them as pack overrides.

            Put old, unconverted mods in retromod-input/ instead.

            On Fabric, Retromod moves these jars into mods/ and asks for one restart.
            Pack authors can load them in place with:
              -Dfabric.addMods=<game-directory>/mods/Retromod
            """);
    }

    /** True only when the declaration starts on the target version. */
    private boolean isExactVersionMatch(String modVersion, String targetVersion) {
        if (modVersion == null) return false;
        // A trailing '-' (">=26.1-") is Fabric's "prereleases included" marker, not the version.
        String declared = modVersion.trim();
        while (declared.endsWith("-")) {
            declared = declared.substring(0, declared.length() - 1).trim();
        }
        if (declared.equals(targetVersion) || declared.equals("=" + targetVersion)) {
            return true;
        }
        for (String prefix : new String[]{">=", "~", "^"}) {
            if (declared.startsWith(prefix)
                    && declared.substring(prefix.length()).trim().equals(targetVersion)) {
                return true;
            }
        }
        return false;
    }

    /** Read the mod's declared Minecraft ranges from its metadata, or an empty list. */
    private List<String> extractModMinecraftRanges(Path jarPath) throws java.io.IOException {
        validateArchiveInput(jarPath);
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            // Quilt metadata owns the loader route when both descriptors are present.
            ZipEntry quiltJson = jar.getEntry("quilt.mod.json");
            if (quiltJson != null) {
                try (InputStream input = jar.getInputStream(quiltJson)) {
                    String version = QuiltMetadataCompat.readMinecraftVersion(input);
                    return version == null ? List.of() : List.of(version);
                }
            }

            // Fabric lists one range or an array of them, any of which it accepts.
            ZipEntry fabricJson = jar.getEntry("fabric.mod.json");
            if (fabricJson != null) {
                List<String> ranges;
                try (InputStream input = jar.getInputStream(fabricJson)) {
                    ranges = FabricMetadataCompat.readMinecraftRanges(
                            ZipSecurity.safeReadAllBytes(input, MAX_METADATA_SIZE));
                }
                if (!ranges.isEmpty()) return ranges;
            }

            // Forge/NeoForge
            ZipEntry modsToml = jar.getEntry("META-INF/mods.toml");
            if (modsToml == null) modsToml = jar.getEntry("META-INF/neoforge.mods.toml");
            if (modsToml != null) {
                String content = readUtf8Metadata(jar, modsToml);
                Pattern p = Pattern.compile("versionRange\\s*=\\s*\"\\[([0-9.]+)");
                Matcher m = p.matcher(content);
                if (m.find()) return List.of(m.group(1));
            }
            
        }
        return List.of();
    }

    private static String readUtf8Metadata(JarFile jar, ZipEntry entry)
            throws java.io.IOException {
        try (InputStream input = jar.getInputStream(entry)) {
            return new String(ZipSecurity.safeReadAllBytes(input, MAX_METADATA_SIZE),
                    StandardCharsets.UTF_8);
        }
    }

    private static void validateArchiveInput(Path jarPath) throws java.io.IOException {
        if (!Files.isRegularFile(jarPath, LinkOption.NOFOLLOW_LINKS)) {
            throw new java.io.IOException("Mod input is not a regular file: " + jarPath);
        }
    }
    
    /** Logs the same restart request shown later in game. */
    private void showRestartMessage() {
        LOGGER.info("Retromod updated {} mod(s). Restart Minecraft to load them:",
            totalTransformed);
        for (String mod : transformedMods) {
            LOGGER.debug(RetromodLog.DETAIL, "  - {}", mod);
        }
        LOGGER.info("Fabric scans mods before Retromod runs, so this one restart is expected.");
    }
}
