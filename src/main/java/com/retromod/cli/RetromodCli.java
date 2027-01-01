/*
 * Retromod: Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux
 */
package com.retromod.cli;

import com.retromod.core.*;
import com.retromod.embedder.*;
import com.retromod.aot.AotCompiler;
import com.retromod.archive.ApiArchiveManager;
import com.retromod.gui.ModComplexityAnalyzer;
import com.retromod.resources.ResourcePackTransformer;
import com.retromod.shim.OfflineRegistration;
import com.retromod.shim.ShimRegistry;
import com.retromod.shim.fabric.*;
import com.retromod.shim.neoforge.*;
import com.retromod.shim.forge.*;
import com.retromod.legacy.*;
import com.retromod.util.ArchivePublication;
import com.retromod.util.JarSignatureSanitizer;
import com.retromod.util.JsonSecurity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Command-line tool that analyzes and transforms mods outside the game. */
public class RetromodCli {

    /**
     * A dotted number anywhere in a version string.
     *
     * <p>Deliberately not {@code String.matches(".*\\d+\\.\\d+.*")}. That form backtracks
     * quadratically on a long run of digits with no dot, and the version can come from a mod's own
     * metadata, so a crafted jar turned a scan of the mods folder into minutes of CPU. Anchoring
     * nothing and using find() is linear.
     */
    private static final java.util.regex.Pattern DOTTED_NUMBER =
            java.util.regex.Pattern.compile("\\d+\\.\\d+");

    private static final Logger LOGGER = LoggerFactory.getLogger("retromod-cli");
    private static final String VERSION = RetromodVersion.RETROMOD_VERSION;
    // The newest Minecraft version the release builds for. Each command can override it with --target.
    private static final String DEFAULT_TARGET_MC_VERSION = "26.4.1";
    private static String TARGET_MC_VERSION = DEFAULT_TARGET_MC_VERSION;
    private static boolean targetMcVersionExplicit;
    private static final Pattern CLIENT_JAR_VERSION = Pattern.compile(
            "^minecraft-(.+)-client\\.jar$", Pattern.CASE_INSENSITIVE);
    private static final Pattern MINECRAFT_VERSION = Pattern.compile(
            "[0-9]+(?:\\.[0-9]+){1,2}(?:-(?:pre|rc)-?[0-9]+)?",
            Pattern.CASE_INSENSITIVE);
    private static final long MAX_VERSION_JSON_BYTES = 2L * 1024 * 1024;
    
    private static ShimRegistry shimRegistry;
    private static ModVersionDetector detector;
    private static ApiArchiveManager archiveManager;
    
    public static void main(String[] args) {
        // The loader API flag may sit anywhere, so it is removed before commands read positions.
        String[] loaderApiFlag = new String[1];
        args = com.retromod.loaderapi.LoaderApiSetting.stripCliFlag(args, loaderApiFlag);
        com.retromod.loaderapi.LoaderApiRuntime.configureForCli(loaderApiFlag[0]);
        // So may --allow-huge-jars and --allow-unverified-jars, which let large jars through.
        args = stripArchiveApprovals(args);

        // No arguments, or help, prints the full command list.
        if (args.length == 0) {
            printUsage();
            return;
        }
        
        shimRegistry = new ShimRegistry();
        detector = new ModVersionDetector();
        archiveManager = new ApiArchiveManager();
        registerAllShims();

        try {
            ModHealthChecker.ensureFoldersExist(Path.of("."));
        } catch (Exception e) {
            // Commands that do not write game folders can still run.
        }

        String command = args[0].toLowerCase();

        // Version-gated helpers read the shared target, even in CLI mode.
        com.retromod.core.RetromodVersion.TARGET_MC_VERSION = TARGET_MC_VERSION;

        // The loader's own jars, so checks that ask whether the host has a class answer as in the game.
        boolean hostJarsGiven = Arrays.asList(args).contains("--host-jar");
        args = applyHostJars(args);
        // Without --host-jar, NeoForge's own jars beside a patched --mc-jar serve, as an installed game keeps them.
        if (!hostJarsGiven) OfflineHostJars.useNextToGameJar(args);

        for (int i = 1; i < args.length - 1; i++) {
            if ("--target".equals(args[i])) {
                String v = args[i + 1].trim();
                if (!v.isEmpty()) {
                    TARGET_MC_VERSION = v;
                    targetMcVersionExplicit = true;
                    com.retromod.core.RetromodVersion.TARGET_MC_VERSION = v;
                    System.out.println("Target Minecraft version: " + TARGET_MC_VERSION);
                }
                break;
            }
        }

        // Offline Forge migration needs an explicit target because no loader is running.
        for (int i = 1; i < args.length - 1; i++) {
            if ("--target-loader".equals(args[i])) {
                String v = args[i + 1].trim().toLowerCase(java.util.Locale.ROOT);
                if (!java.util.List.of("fabric", "quilt", "forge", "neoforge").contains(v)) {
                    System.err.println("Unknown --target-loader '" + args[i + 1].trim()
                            + "'. Use fabric, quilt, forge, or neoforge.");
                    System.exit(1);
                }
                if ("neoforge".equals(v)) {
                    com.retromod.util.McReflect.setForceNeoForge(true);
                }
                // Forge keeps classes that the stand-ins for other loaders would replace.
                if ("forge".equals(v)) {
                    com.retromod.util.McReflect.setForceForge(true);
                }
                // A jar built for several loaders is translated through this loader's metadata.
                ModVersionDetector.setDefaultPreferredLoader(v);
                System.out.println("Target loader: " + v);
                break;
            }
        }

        try {
            switch (command) {
                case "analyze" -> analyzeCommand(args);
                case "transform" -> transformCommand(args);
                case "aot" -> aotCommand(args);
                case "embed" -> embedCommand(args);
                case "batch" -> batchCommand(args);
                case "diff" -> diffCommand(args);
                case "archive" -> archiveCommand(args);
                case "shims" -> shimsCommand(args);
                case "legacy" -> legacyCommand(args);
                case "overrides" -> overridesCommand(args);
                case "prepare" -> prepareCommand(args);
                case "resourcepack" -> resourcePackCommand(args);
                case "score" -> scoreCommand(args);
                case "devhelp", "migrate" -> devhelpCommand(args);
                case "autofix" -> autofixCommand(args);
                case "gaps" -> gapsCommand(args);
                case "mixin-scan" -> mixinScanCommand(args);
                case "export" -> exportCommand(args);
                case "cache" -> cacheCommand(args);
                case "loader-api-coverage" -> loaderApiCoverageCommand(args);
                case "help", "-h", "--help" -> printUsage();
                case "version", "-v", "--version" -> 
                    System.out.println("Retromod CLI v" + VERSION + " (Target: MC " + TARGET_MC_VERSION + ")");
                default -> {
                    System.err.println("Unknown command: " + command);
                    printUsage();
                    System.exit(1);
                }
            }
        } catch (Exception e) {
            System.err.println("Retromod could not finish: " + describeFailure(e));
            if (System.getenv("RETROMOD_DEBUG") != null) {
                e.printStackTrace();
            } else {
                System.err.println("Set RETROMOD_DEBUG=1 to print the stack trace.");
            }
            System.exit(1);
        } finally {
            archiveManager.shutdown();
        }
    }
    
    /** Removes {@code --allow-huge-jars} and {@code --allow-unverified-jars} and applies them for this run. */
    static String[] stripArchiveApprovals(String[] args) {
        List<String> kept = new ArrayList<>(args.length);
        for (String arg : args) {
            if ("--allow-huge-jars".equals(arg)) {
                com.retromod.core.ArchiveAdmission.allowHugeJarsForThisRun();
            } else if ("--allow-unverified-jars".equals(arg)) {
                com.retromod.core.ArchiveAdmission.allowUnverifiedJarsForThisRun();
            } else {
                kept.add(arg);
            }
        }
        return kept.toArray(new String[0]);
    }

    private static void registerAllShims() {
        // This helper recognizes the old annotation shape and leaves newer mods alone.
        try {
            com.retromod.shim.forge.Forge1122LifecycleSynthetics.register(
                    RetromodTransformer.getInstance());
        } catch (Exception ignored) {
        }

        // Fabric shims: complete 1.14.4 to 26.1 chain
        shimRegistry.register(new Fabric_1_14_4_to_1_15_2());
        shimRegistry.register(new Fabric_1_15_2_to_1_16_5());
        shimRegistry.register(new Fabric_1_16_5_to_1_17());
        shimRegistry.register(new Fabric_1_17_to_1_17_1());
        shimRegistry.register(new Fabric_1_17_1_to_1_18());
        shimRegistry.register(new Fabric_1_18_to_1_18_1());
        shimRegistry.register(new Fabric_1_18_1_to_1_18_2());
        shimRegistry.register(new Fabric_1_18_2_to_1_19());
        shimRegistry.register(new Fabric_1_19_to_1_19_1());
        shimRegistry.register(new Fabric_1_19_1_to_1_19_2());
        shimRegistry.register(new Fabric_1_19_2_to_1_19_3());
        shimRegistry.register(new Fabric_1_19_3_to_1_19_4());
        shimRegistry.register(new Fabric_1_19_4_to_1_20());
        shimRegistry.register(new Fabric_1_20_to_1_20_1());
        shimRegistry.register(new Fabric_1_20_1_to_1_20_2());
        shimRegistry.register(new Fabric_1_20_2_to_1_20_3());
        shimRegistry.register(new Fabric_1_20_3_to_1_20_4());
        shimRegistry.register(new Fabric_1_20_4_to_1_20_5());
        shimRegistry.register(new Fabric_1_20_5_to_1_20_6());
        shimRegistry.register(new Fabric_1_20_6_to_1_21());
        shimRegistry.register(new Fabric_1_21_to_1_21_1());
        shimRegistry.register(new Fabric_1_21_1_to_1_21_2());
        shimRegistry.register(new Fabric_1_21_2_to_1_21_3());
        shimRegistry.register(new Fabric_1_21_3_to_1_21_4());
        shimRegistry.register(new Fabric_1_21_4_to_1_21_5());
        shimRegistry.register(new Fabric_1_21_5_to_1_21_6());
        shimRegistry.register(new Fabric_1_21_6_to_1_21_7());
        shimRegistry.register(new Fabric_1_21_7_to_1_21_8());
        shimRegistry.register(new Fabric_1_21_8_to_1_21_9());
        shimRegistry.register(new Fabric_1_21_9_to_1_21_10());
        shimRegistry.register(new Fabric_1_21_10_to_1_21_11());
        shimRegistry.register(new Fabric_1_21_11_to_26_1());

        // NeoForge shims
        shimRegistry.register(new NeoForge_1_21_to_1_21_1());
        shimRegistry.register(new NeoForge_1_21_1_to_1_21_2());
        shimRegistry.register(new NeoForge_1_21_2_to_1_21_3());
        shimRegistry.register(new NeoForge_1_21_3_to_1_21_4());
        shimRegistry.register(new NeoForge_1_21_4_to_1_21_5());
        shimRegistry.register(new NeoForge_1_21_5_to_1_21_6());
        shimRegistry.register(new NeoForge_1_21_6_to_1_21_7());
        shimRegistry.register(new NeoForge_1_21_7_to_1_21_8());
        shimRegistry.register(new NeoForge_1_21_8_to_1_21_9());
        shimRegistry.register(new NeoForge_1_21_9_to_1_21_10());
        shimRegistry.register(new NeoForge_1_21_10_to_1_21_11());
        
        // Forge shims: complete 1.21 to 26.1 chain (step by step)
        shimRegistry.register(new Forge_1_21_to_1_21_1());
        shimRegistry.register(new Forge_1_21_1_to_1_21_2());
        shimRegistry.register(new Forge_1_21_2_to_1_21_3());
        shimRegistry.register(new Forge_1_21_3_to_1_21_4());
        shimRegistry.register(new Forge_1_21_4_to_1_21_5());
        shimRegistry.register(new Forge_1_21_5_to_1_21_6());
        shimRegistry.register(new Forge_1_21_6_to_1_21_7());
        shimRegistry.register(new Forge_1_21_7_to_1_21_8());
        shimRegistry.register(new Forge_1_21_8_to_1_21_9());
        shimRegistry.register(new Forge_1_21_9_to_1_21_10());
        shimRegistry.register(new Forge_1_21_10_to_1_21_11());
        
        // Forge shims: legacy Forge to NeoForge transition
        shimRegistry.register(new Forge_1_20_to_NeoForge_1_21());

        // Pick up the service-loaded API shims; the block above only covers version-jump
        // shims. Dedupe by class so a shim doesn't double-fire.
        java.util.Set<Class<?>> already = new java.util.HashSet<>();
        for (VersionShim s : shimRegistry.getAllShims()) already.add(s.getClass());
        for (VersionShim s : java.util.ServiceLoader.load(VersionShim.class)) {
            if (already.add(s.getClass())) {
                shimRegistry.register(s);
            }
        }
    }
    
    private static void analyzeCommand(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("Usage: analyze <mod.jar>");
            System.exit(1);
        }
        
        Path modPath = Path.of(args[1]);
        if (!Files.exists(modPath)) {
            System.err.println("File not found: " + modPath);
            System.exit(1);
        }
        
        System.out.println("Retromod analysis");
        System.out.println("File: " + modPath.getFileName());
        System.out.println("Size: " + Files.size(modPath) / 1024 + " KB");
        
        ModVersionInfo info = detector.detectVersion(modPath);
        
        if (info == null) {
            System.out.println();
            System.out.println("Retromod could not read supported mod metadata from this jar.");
            System.out.println("Check that it is a Fabric, Quilt, NeoForge, or Forge mod.");
            return;
        }
        
        printSection("Mod");
        System.out.println("ID: " + info.modId());
        System.out.println("Version: " + info.modVersion());
        System.out.println("Built for Minecraft: " + info.targetMcVersion());
        System.out.println("Loader: " + info.modLoaderType());
        System.out.println("Loader version: "
            + (info.modLoaderVersion() != null ? info.modLoaderVersion() : "not declared"));

        printSection("Packages (" + info.modPackages().size() + ")");
        int pkgCount = 0;
        for (String pkg : info.modPackages()) {
            if (pkgCount++ < 10) {
                System.out.println("  " + pkg.replace('/', '.'));
            }
        }
        if (info.modPackages().size() > 10) {
            System.out.println("  and " + (info.modPackages().size() - 10) + " more");
        }

        printSection("Compatibility");
        
        if (info.needsTransformation(TARGET_MC_VERSION)) {
            System.out.println("This mod needs changes for Minecraft " + TARGET_MC_VERSION + ".");
            
            List<VersionShim> chain = shimRegistry.findShimChain(
                info.modLoaderType(),
                info.targetMcVersion(),
                TARGET_MC_VERSION
            );
            
            if (chain.isEmpty()) {
                System.out.println("Retromod does not have a complete version path for this combination.");
            } else {
                System.out.println("Version path:");
                for (VersionShim shim : chain) {
                    System.out.println("  " + shim.getShimName());
                }
            }
        } else {
            System.out.println("No version change is needed.");
        }

        ModComplexityAnalyzer.ComplexityReport complexityReport =
            new ModComplexityAnalyzer().analyze(modPath);

        printSection("Scan");
        System.out.println("Score: " + complexityReport.score() + "/100");
        printRiskFactors(complexityReport.riskFactors());
        System.out.println("The score counts parts of the jar that translation often has to rebuild. "
            + "Retromod translates the mod whatever the score. aot --skip-risky skips a mod that "
            + "scores " + ModComplexityAnalyzer.SKIP_SCORE + " or more.");
    }

    private static void printSection(String title) {
        System.out.println();
        System.out.println(title);
    }

    private static void printRiskFactors(List<String> riskFactors) {
        if (riskFactors.isEmpty()) {
            return;
        }
        System.out.println("What the scan found:");
        for (String factor : riskFactors) {
            System.out.println("  - " + factor);
        }
    }

    /**
     * Loads the exact target-method index used by automatic Mixin translation. A normal game launch
     * discovers this JAR from its classpath. Offline commands need an explicit path because Maven,
     * a packaged CLI, and third-party launchers arrange Minecraft files differently.
     */
    private static void initializeMixinTargetIndex(
            RetromodTransformer transformer, Path mcJarPath) {
        if (mcJarPath == null) {
            indexInstalledMinecraft(transformer);
            return;
        }
        if (!Files.isRegularFile(mcJarPath)) {
            throw new IllegalArgumentException("Target Minecraft JAR not found: " + mcJarPath);
        }
        transformer.initFuzzyResolver(mcJarPath);
        var resolver = transformer.getFuzzyResolver();
        if (resolver == null || !resolver.isIndexed()) {
            throw new IllegalArgumentException(
                    "Could not index target Minecraft JAR: " + mcJarPath);
        }
        System.out.println("Loaded target method index: " + mcJarPath.getFileName()
                + " (" + resolver.getIndexedMethodCount() + " methods)");
    }

    /**
     * Index an installed copy of the target Minecraft version when no {@code --mc-jar} was given.
     *
     * <p>Several checks are only as good as what Retromod can read about the host. Whether a class
     * can be extended, and whether a call target is an interface, are questions about the version
     * being translated to, and with nothing indexed they fall back to tables that are right only
     * for the versions they were written against. A launcher usually has the jar on disk already,
     * so look there before giving up.
     *
     * <p>This is best effort and stays quiet when it finds nothing. An explicit {@code --mc-jar}
     * that cannot be read is an error, because the user asked for it; a guess that does not pan out
     * is not. Pass {@code --mc-jar} to be certain which jar is used.
     */
    private static void indexInstalledMinecraft(RetromodTransformer transformer) {
        Path found = com.retromod.core.FuzzyMethodResolver.findMcJarByVersion(TARGET_MC_VERSION);
        if (found == null) return;
        try {
            transformer.initFuzzyResolver(found);
        } catch (RuntimeException e) {
            return;
        }
        var resolver = transformer.getFuzzyResolver();
        if (resolver == null || !resolver.isIndexed()) return;
        System.out.println("Using installed Minecraft " + TARGET_MC_VERSION + " for host checks: "
                + found + " (" + resolver.getIndexedClassCount() + " classes). "
                + "Pass --mc-jar to choose a different one.");
    }

    /** The jar score indexes: --mc-jar when given, else an installed copy of the target version. */
    static Path scoreMinecraftJar(Path requested) {
        if (requested != null) return requested;
        return com.retromod.core.FuzzyMethodResolver.findMcJarByVersion(TARGET_MC_VERSION);
    }

    /**
     * Keep version-gated shims and polyfills aligned with the exact Minecraft JAR used by the
     * automatic Mixin translator. If both inputs identify a version, they must agree.
     */
    static void configureTargetFromMinecraftJar(Path mcJarPath) {
        if (mcJarPath == null) return;
        String inferred = inferMinecraftVersion(mcJarPath);
        if (targetMcVersionExplicit) {
            if (inferred == null) {
                System.err.println("WARN: could not infer a Minecraft version from "
                        + mcJarPath.getFileName() + "; using explicit --target "
                        + TARGET_MC_VERSION + ".");
                return;
            }
            if (!sameMilestone(inferred, TARGET_MC_VERSION)) {
                throw new IllegalArgumentException("--target " + TARGET_MC_VERSION
                        + " does not match Minecraft JAR version " + inferred
                        + ": " + mcJarPath);
            }
            return;
        }
        if (inferred == null) {
            System.err.println("WARN: could not infer a Minecraft version from "
                    + mcJarPath.getFileName() + "; using default target "
                    + TARGET_MC_VERSION + ".");
            return;
        }
        if (sameMilestone(inferred, TARGET_MC_VERSION)) return;
        TARGET_MC_VERSION = inferred;
        RetromodVersion.TARGET_MC_VERSION = inferred;
        System.out.println("Target Minecraft version: " + inferred
                + " (read from " + mcJarPath.getFileName() + ")");
    }

    /**
     * Whether two version strings name the same milestone.
     *
     * <p>A pre-release jar reports its own id, so {@code 26.3-pre-2} would not equal a
     * {@code --target 26.3} the user reasonably typed, and the command refused a jar that is
     * exactly the right one. The shim registry already knows every spelling a milestone answers to,
     * so ask it rather than comparing the raw strings.
     */
    private static boolean sameMilestone(String left, String right) {
        if (left == null || right == null) return false;
        if (left.equals(right)) return true;
        return com.retromod.shim.ShimRegistry.resolveVersion(left)
                .equals(com.retromod.shim.ShimRegistry.resolveVersion(right));
    }

    /** Reads the official version.json, with a standard client filename as a fallback. */
    static String inferMinecraftVersion(Path mcJarPath) {
        if (mcJarPath == null || !Files.isRegularFile(mcJarPath)) return null;
        try (JarFile jar = new JarFile(mcJarPath.toFile())) {
            var entry = jar.getJarEntry("version.json");
            if (entry != null) {
                try (InputStream input = jar.getInputStream(entry)) {
                    String content = JsonSecurity.readUtf8(input, MAX_VERSION_JSON_BYTES,
                            JsonSecurity.DEFAULT_MAX_DEPTH, "version.json");
                    var root = com.google.gson.JsonParser.parseString(content).getAsJsonObject();
                    if (root.has("id")) {
                        String id = root.get("id").getAsString();
                        if (MINECRAFT_VERSION.matcher(id).matches()) return id;
                    }
                }
            }
        } catch (Exception ignored) {
            // A readable class JAR without version.json can still use the filename fallback.
        }

        Matcher filename = CLIENT_JAR_VERSION.matcher(mcJarPath.getFileName().toString());
        if (!filename.matches()) return null;
        String version = filename.group(1);
        return MINECRAFT_VERSION.matcher(version).matches() ? version : null;
    }

    /** Prepares a mod with the AOT compiler. */
    private static void aotCommand(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("Usage: aot [--skip-risky] <mod.jar> [--output <output.jar>] "
                    + "[--mc-jar <target.jar>]");
            System.exit(1);
        }

        boolean skipRisky = false;
        Path modPath = null;
        Path outputPath = null;
        Path mcJarPath = null;

        for (int i = 1; i < args.length; i++) {
            if ("--skip-risky".equals(args[i])) {
                skipRisky = true;
            } else if ("--force".equals(args[i])) {
                // Accepted so older scripts keep working. aot now tries every mod by default.
            } else if ("--output".equals(args[i]) && i + 1 < args.length) {
                outputPath = Path.of(args[++i]);
            } else if ("--mc-jar".equals(args[i]) && i + 1 < args.length) {
                mcJarPath = Path.of(args[++i]);
            } else if (modPath == null) {
                modPath = Path.of(args[i]);
            }
        }

        if (modPath == null) {
            System.err.println("Usage: aot [--skip-risky] <mod.jar> [--output <output.jar>] "
                    + "[--mc-jar <target.jar>]");
            System.exit(1);
        }

        if (outputPath != null) {
            requireDistinctPaths(modPath, outputPath, "AOT output");
        }

        configureTargetFromMinecraftJar(mcJarPath);
        initializeMixinTargetIndex(RetromodTransformer.getInstance(), mcJarPath);

        System.out.println("Preparing " + modPath.getFileName());

        // The scan decides nothing unless --skip-risky asks it to.
        if (skipRisky) {
            ModComplexityAnalyzer.ComplexityReport complexityReport =
                new ModComplexityAnalyzer().analyze(modPath);
            if (complexityReport.highScore()) {
                System.out.println();
                System.out.println("Skipped this mod because --skip-risky is set and its scan scored "
                    + complexityReport.score() + "/100, at or above " + ModComplexityAnalyzer.SKIP_SCORE + ".");
                printRiskFactors(complexityReport.riskFactors());
                System.out.println("Run the command without --skip-risky to translate it.");
                return;
            }
        }

        AotCompiler compiler = AotCompiler.forOfflineInputs(shimRegistry, TARGET_MC_VERSION);

        // These bridges must be registered before compilation so their rewritten
        // references can be embedded in the output jar.
        try {
            com.retromod.shim.forge.ForgeNeoForgeSynthetics.registerAll(
                    RetromodTransformer.getInstance(), TARGET_MC_VERSION);
        } catch (Exception e) {
            // Other AOT repairs can still produce a useful result.
        }

        long startTime = System.currentTimeMillis();
        Path result = compiler.compileModAot(modPath, true);
        long duration = System.currentTimeMillis() - startTime;

        // Only the generated jar may receive embedded classes. Its cached copy is removed when a
        // stand-in could not be embedded, so neither it nor --output publishes a broken jar.
        if (!result.equals(modPath)) {
            com.retromod.core.SyntheticEmbedder.embedIntoJarOrDiscard(result,
                    modPath.getFileName().toString(), RetromodTransformer.getInstance(),
                    com.retromod.core.SyntheticLibraries.NONE);
            com.retromod.core.ModuleInfoRepair.dropInvalid(result);
        }

        // The compiler writes into its own cache, so honour an explicit destination.
        if (outputPath != null && !result.equals(modPath)) {
            Path parent = outputPath.toAbsolutePath().getParent();
            if (parent != null) Files.createDirectories(parent);
            ArchivePublication.copyReplacing(result, outputPath);
            result = outputPath;
        }

        System.out.println("Output: " + result.getFileName());
        System.out.println("Time: " + duration + " ms");

        if (result.equals(modPath)) {
            System.out.println("No new jar was needed.");
        } else {
            System.out.println("The prepared jar includes transformed bytecode and any required compatibility classes.");
        }

        // Check the jar this command leaves behind, as transform and batch do.
        verifyIfRequested(result, modPath.getFileName().toString(), args);
    }

    /** Transform a mod using JIT-style transformation (writes to a new JAR). */
    private static void transformCommand(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("Usage: transform <mod.jar> [--output <output.jar>] "
                    + "[--mc-jar <target.jar>]");
            System.exit(1);
        }
        
        Path modPath = Path.of(args[1]);
        Path outputPath = modPath.resolveSibling(
            modPath.getFileName().toString().replace(".jar", "-transformed.jar")
        );
        Path mcJarPath = null;
        
        for (int i = 2; i < args.length; i++) {
            if ("--output".equals(args[i]) && i + 1 < args.length) {
                outputPath = Path.of(args[++i]);
            } else if ("--mc-jar".equals(args[i]) && i + 1 < args.length) {
                mcJarPath = Path.of(args[++i]);
            }
        }

        requireDistinctPaths(modPath, outputPath, "transform output");
        
        configureTargetFromMinecraftJar(mcJarPath);
        System.out.println("Updating " + modPath.getFileName() + " for Minecraft " + TARGET_MC_VERSION);
        System.out.println("Output: " + outputPath.getFileName());
        
        ModVersionInfo info = detector.detectVersion(modPath);
        if (info == null) {
            System.err.println("Retromod could not read supported mod metadata from this jar.");
            System.exit(1);
        }

        RetromodTransformer transformer = RetromodTransformer.getInstance();
        transformer.resetOfflineRegistrations();
        initializeMixinTargetIndex(transformer, mcJarPath);

        String sourceMcVersion = info.targetMcVersion();
        // A Forge mod's SRG ids mean what they meant in its own version, and some redirects
        // apply only to mods built before a given version.
        transformer.setSrgSourceVersion(isUnknownSourceVersion(sourceMcVersion) ? null : sourceMcVersion);
        transformer.setModSourceVersion(isUnknownSourceVersion(sourceMcVersion) ? null : sourceMcVersion);
        transformer.setModSourceJar(modPath);
        boolean sourceUnknown = isUnknownSourceVersion(sourceMcVersion);
        // A Fabric jar without a Minecraft constraint can still be current; its classes decide, as in the game.
        if (sourceUnknown && builtForTargetByEvidence(info, modPath)) {
            System.out.println(modPath.getFileName() + " names no Minecraft version, but its classes are built for "
                    + "Minecraft " + TARGET_MC_VERSION + ". No changes were made.");
            return;
        }
        List<VersionShim> versionShims;
        if (sourceUnknown) {
            System.err.println("Retromod could not determine the source Minecraft version.");
            System.err.println("It will try every shim that applies to the target.");
            versionShims = unknownSourceShims(info.modLoaderType());
        } else {
            versionShims = shimRegistry.findTranslationShims(info.modLoaderType(), sourceMcVersion,
                    TARGET_MC_VERSION, com.retromod.util.McReflect.isNeoForge());
            for (VersionShim shim : versionShims) {
                System.out.println("Applying: " + shim.getShimName());
            }
        }

        // The game's order, so this jar gets the redirects a running game would give it.
        OfflineRegistration.Counts applied = registerForTarget(transformer, info, versionShims);
        if (applied.intermediaryMappings() > 0) {
            System.out.println("Applied intermediary->Mojang member mappings ("
                    + applied.intermediaryMappings() + ").");
        }
        // An unknown source still writes a jar, since every shim was tried.
        if (!sourceUnknown) {
            if (versionShims.isEmpty() && applied.apiShims() == 0 && applied.classMoves() == 0) {
                System.out.println("No applicable changes were found.");
                return;
            }
            if (applied.apiShims() > 0) {
                System.out.println("Applied " + applied.apiShims() + " API shim(s).");
            }
            if (applied.classMoves() > 0) {
                System.out.println("Applied " + applied.classMoves() + " vanilla 26.1 class move(s).");
            }
        }

        // The embed rewrites the output under the same allowance as the transform.
        try (com.retromod.util.ArchiveLimits.Scope admitted =
                com.retromod.core.ArchiveAdmission.admit(modPath)) {
            transformJar(modPath, outputPath, transformer, info);
            com.retromod.core.SyntheticEmbedder.embedIntoJarOrDiscard(outputPath,
                    modPath.getFileName().toString(), transformer,
                    com.retromod.core.SyntheticLibraries.NONE);
            com.retromod.core.ModuleInfoRepair.dropInvalid(outputPath);
        }
        com.retromod.mixin.MixinShadowGate.finishMod();
        reportMissingFabricApi(outputPath, modPath, info);
        System.out.println("Updated: " + outputPath);
        verifyIfRequested(outputPath, modPath.getFileName().toString(), args);
    }

    /** Registers matching-loader shims whose target is not newer than the requested host. */
    static void registerAllShimsGated(
            RetromodTransformer transformer, String modLoader) {
        for (VersionShim shim : OfflineRegistration.inRuntimeOrder(unknownSourceShims(modLoader))) {
            shim.registerRedirects(transformer);
        }
    }

    /** Every matching-loader shim whose target is not newer than the requested host. */
    static List<VersionShim> unknownSourceShims(String modLoader) {
        ensureShimRegistry();
        return shimRegistry.findShimsForUnknownSource(modLoader, TARGET_MC_VERSION);
    }

    /** Registers {@code versionShims} and what a running game registers around them, in the game's order. */
    static OfflineRegistration.Counts registerForTarget(RetromodTransformer transformer,
            ModVersionInfo info, List<VersionShim> versionShims) {
        ensureShimRegistry();
        return OfflineRegistration.register(transformer, shimRegistry, info, TARGET_MC_VERSION,
                versionShims);
    }

    private static void ensureShimRegistry() {
        if (shimRegistry == null) {
            // Tests can call these helpers without running main().
            shimRegistry = new ShimRegistry();
            registerAllShims();
        }
    }

    /** Adds the replacement APIs required by a mod. */
    private static void embedCommand(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("Usage: embed <mod.jar>");
            System.exit(1);
        }
        
        Path modPath = Path.of(args[1]);
        
        System.out.println("Adding replacement APIs to " + modPath.getFileName());
        
        ModVersionInfo info = detector.detectVersion(modPath);
        if (info == null) {
            System.err.println("Retromod could not read supported mod metadata from this jar.");
            System.exit(1);
        }
        
        int exitCode = printEmbedResult(new ApiEmbedder().embedRemovedApis(modPath, info),
                System.out, System.err);
        if (exitCode != 0) System.exit(exitCode);
    }

    /** Prints what an embed run wrote and returns the exit code. */
    static int printEmbedResult(ApiEmbedder.EmbedResult result, PrintStream out, PrintStream err) {
        if (result.outputJar() == null) {
            out.println("This mod uses no removed API that Retromod can replace. No jar was written.");
            return 0;
        }
        out.println("Output: " + result.outputJar());
        // A jar with no replacement classes changes nothing, so it is not a success.
        if (result.embeddedClasses() == 0) {
            err.println("Retromod found no archived classes for the removed APIs this mod uses, "
                    + "so the output jar has none. Put the archive named in the log in "
                    + "config/retromod/api-archive/ and run embed again.");
            return 1;
        }
        out.println("Replacement classes added: " + result.embeddedClasses());
        return 0;
    }
    
    /**
     * Registers the version shims and what a running game registers around them, in the game's
     * order. Returns a short summary when anything besides the version shims was added.
     */
    static String registerAuxiliaryRedirects(
            RetromodTransformer transformer, ModVersionInfo info, List<VersionShim> versionShims) {
        OfflineRegistration.Counts applied = registerForTarget(transformer, info, versionShims);
        if (applied.apiShims() == 0 && applied.classMoves() == 0
                && applied.intermediaryMappings() == 0 && applied.srgMappings() == 0) {
            return null;
        }
        return "Applied alongside the version chain: " + applied.apiShims() + " API shim(s), "
                + applied.classMoves() + " class move(s), " + applied.intermediaryMappings()
                + " member mapping(s), " + applied.srgMappings() + " SRG mapping(s).";
    }

    /** Registers the API shims for {@code modLoader}, in the order a running game registers them. */
    static int registerApiRedirects(
            RetromodTransformer transformer, String modLoader, List<VersionShim> chain) {
        return OfflineRegistration.registerApiShims(
                transformer, shimRegistry, modLoader, TARGET_MC_VERSION, chain);
    }

    /** What a batch did with each jar, so {@code prepare} can install only translated ones. */
    enum BatchStatus { UPDATED, METADATA_ONLY, COPIED, SKIPPED, FAILED }

    /** One jar of a batch: its source, the jar written for it or null, and why. */
    record BatchEntry(Path source, Path output, BatchStatus status, ModVersionInfo info, String detail) {}

    /** The folder a batch wrote to and one entry per jar it looked at. */
    record BatchResult(Path outputFolder, List<BatchEntry> entries) {}

    private static BatchResult batchCommand(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("Usage: batch <mods-folder> [--output <output-folder>] [--aot] "
                    + "[--mc-jar <target.jar>]");
            System.exit(1);
        }
        
        Path modsFolder = Path.of(args[1]);
        Path outputFolder = modsFolder.resolve("retromod-output");
        boolean useAot = false;
        Path mcJarPath = null;
        // A check of the game against the CLI: each jar gets what the host's entry point registers for every mod.
        String gameRegistrationLoader = null;
        
        for (int i = 2; i < args.length; i++) {
            if ("--output".equals(args[i]) && i + 1 < args.length) {
                outputFolder = Path.of(args[++i]);
            } else if ("--aot".equals(args[i])) {
                useAot = true;
            } else if ("--mc-jar".equals(args[i]) && i + 1 < args.length) {
                mcJarPath = Path.of(args[++i]);
            } else if ("--game-registration".equals(args[i])) {
                gameRegistrationLoader = gameEntryPointLoader(optionValue(args, "--target-loader"));
            }
        }

        requireDistinctPaths(modsFolder, outputFolder, "batch output directory");

        configureTargetFromMinecraftJar(mcJarPath);
        initializeMixinTargetIndex(RetromodTransformer.getInstance(), mcJarPath);
        
        Files.createDirectories(outputFolder);
        
        System.out.println("Retromod batch");
        System.out.println("Input:  " + modsFolder);
        System.out.println("Output: " + outputFolder);
        System.out.println("Mode:   " + (useAot ? "precompile" : "transform"));
        System.out.println();
        
        File[] modFiles = modsFolder.toFile().listFiles(
            (dir, name) -> name.endsWith(".jar") && !name.contains("-aot") && !name.contains("-transformed")
        );
        
        List<BatchEntry> entries = new ArrayList<>();
        if (modFiles == null || modFiles.length == 0) {
            System.out.println("No JAR files found.");
            return new BatchResult(outputFolder, entries);
        }
        // A library goes first, so the addons built on it can reuse its stand-in classes.
        modFiles = com.retromod.core.SyntheticLibraries.librariesFirst(
                Arrays.asList(modFiles), File::toPath).toArray(File[]::new);
        com.retromod.core.SyntheticLibraries libraries =
                com.retromod.core.SyntheticLibraries.create();
        
        int processed = 0, skipped = 0, failed = 0;
        long totalTime = 0;
        
        AotCompiler aotCompiler = useAot
                ? AotCompiler.forOfflineInputs(shimRegistry, TARGET_MC_VERSION)
                : null;
        
        for (int i = 0; i < modFiles.length; i++) {
            File modFile = modFiles[i];
            System.out.printf("[%d/%d] %s... ", i + 1, modFiles.length, modFile.getName());
            // Kept outside the try, so a failure after detection still says which Minecraft the jar is for.
            ModVersionInfo info = null;
            com.retromod.util.ArchiveLimits.Scope admitted = null;
            
            try {
                long start = System.currentTimeMillis();
                // A jar over 1 GB passes the archive check first; one over 25 GB needs --allow-huge-jars.
                admitted = com.retromod.core.ArchiveAdmission.admit(modFile.toPath());
                
                info = detector.detectVersion(modFile.toPath());
                if (info == null) {
                    System.out.println("skipped: no supported mod metadata");
                    entries.add(new BatchEntry(modFile.toPath(), null, BatchStatus.SKIPPED, null,
                            "no supported mod metadata"));
                    skipped++;
                    continue;
                }
                
                // Current unobfuscated hosts still need relaxed loader metadata.
                boolean needs26Patch = TARGET_MC_VERSION.startsWith("26.");
                boolean needsBytecodeTransform = info.needsTransformation(TARGET_MC_VERSION);
                boolean sourceVersionUnknown = isUnknownSourceVersion(info.targetMcVersion());
                boolean hasApiRepairs = !shimRegistry.findApiShimsForLoader(
                        info.modLoaderType(), TARGET_MC_VERSION).isEmpty();
                // A current jar that names no Minecraft version is copied byte for byte, as the game does.
                if (sourceVersionUnknown && builtForTargetByEvidence(info, modFile.toPath())) {
                    Path copied = outputFolder.resolve(modFile.getName());
                    ArchivePublication.copyReplacing(modFile.toPath(), copied);
                    // A current library copied as it is is still one the mods after it build on.
                    libraries.add(copied);
                    System.out.println("copied: its classes are built for Minecraft " + TARGET_MC_VERSION);
                    entries.add(new BatchEntry(modFile.toPath(), copied, BatchStatus.COPIED,
                            info, "classes built for Minecraft " + TARGET_MC_VERSION));
                    skipped++;
                    continue;
                }
                // The user explicitly staged this batch. Unknown sources take the loader-safe
                // fallback, while same-version inputs still receive matching API repairs.
                if (!needsBytecodeTransform && (sourceVersionUnknown || hasApiRepairs)) {
                    needsBytecodeTransform = true;
                }

                Path outputPath = outputFolder.resolve(modFile.getName());
                String status;

                if (needsBytecodeTransform) {
                    if (useAot) {
                        Path result = aotCompiler.compileModAot(
                                modFile.toPath(), true, libraries);
                        // Copy the prepared jar before the shared metadata pass.
                        outputPath = outputFolder.resolve(
                            modFile.getName().replace(".jar", "-aot.jar"));
                        ArchivePublication.copyReplacing(result, outputPath);
                    } else {
                        RetromodTransformer transformer = RetromodTransformer.getInstance();
                        transformer.resetOfflineRegistrations();
                        // The game registers before it reads any mod, so a check of it does too.
                        if (gameRegistrationLoader != null) {
                            com.retromod.core.GameRegistration.register(transformer, gameRegistrationLoader,
                                    TARGET_MC_VERSION);
                        }
                        // As in transform: the mod's own version decides its SRG ids and skips
                        // redirects limited to older mods. The reset above cleared both.
                        String modSource = sourceVersionUnknown ? null : info.targetMcVersion();
                        transformer.setSrgSourceVersion(modSource);
                        transformer.setModSourceVersion(modSource);
                        transformer.setModSourceJar(modFile.toPath());
                        List<VersionShim> versionShims = sourceVersionUnknown
                                ? unknownSourceShims(info.modLoaderType())
                                : shimRegistry.findTranslationShims(info.modLoaderType(),
                                        info.targetMcVersion(), TARGET_MC_VERSION,
                                        com.retromod.util.McReflect.isNeoForge());
                        // As in the game, an addon's frames and shapes can read the libraries translated before it.
                        // They are set before registration, where the GeckoLib moves read which GeckoLib a library holds.
                        transformer.setLinkedLibraries(libraries);
                        try {
                            if (gameRegistrationLoader == null) {
                                // The same registration as the single-mod command, in the game's order.
                                registerAuxiliaryRedirects(transformer, info, versionShims);
                            }
                            transformJar(modFile.toPath(), outputPath, transformer, info);
                        } finally {
                            transformer.clearLinkedLibraries();
                        }
                    }
                    status = "updated";
                } else if (!needs26Patch) {
                    ArchivePublication.copyReplacing(modFile.toPath(), outputPath);
                    libraries.add(outputPath);
                    verifyIfRequested(outputPath, modFile.getName(), args);
                    System.out.println("copied: no changes needed");
                    entries.add(new BatchEntry(modFile.toPath(), outputPath, BatchStatus.COPIED, info,
                            "no changes needed"));
                    skipped++;
                    continue;
                } else {
                    ArchivePublication.copyReplacing(modFile.toPath(), outputPath);
                    status = "metadata updated";
                }

                if (needs26Patch) {
                    patchModMetadata(outputPath, com.retromod.resources.MigrationContext.Loader
                            .forTransform(info.modLoaderType()));
                }
                RetromodTransformer rt = RetromodTransformer.getInstance();
                String embLoader = info.modLoaderType();
                // These stand-ins carry Forge and NeoForge class names that older hosts still ship.
                if (needs26Patch && ("neoforge".equalsIgnoreCase(embLoader)
                        || "forge".equalsIgnoreCase(embLoader))) {
                    try {
                        com.retromod.shim.forge.ForgeNeoForgeSynthetics.registerAll(rt, TARGET_MC_VERSION);
                    } catch (Exception e) {
                        // The embed below still relocates every stand-in registered before.
                    }
                }
                // Reference scanning embeds only the replacement classes this jar uses, on every
                // target. A jar that still names one is removed and this mod counts as failed.
                com.retromod.core.SyntheticEmbedder.embedIntoJarOrDiscard(
                        outputPath, modFile.getName(), rt, libraries);
                com.retromod.core.ModuleInfoRepair.dropInvalid(outputPath);
                // An AOT jar was checked when it was compiled.
                if (needsBytecodeTransform && !useAot) {
                    reportMissingFabricApi(outputPath, modFile.toPath(), info);
                }

                libraries.add(outputPath);
                verifyIfRequested(outputPath, modFile.getName(), args);

                long elapsed = System.currentTimeMillis() - start;
                totalTime += elapsed;
                System.out.printf("%s (%d ms)%n", status, elapsed);
                entries.add(new BatchEntry(modFile.toPath(), outputPath, needsBytecodeTransform
                        ? BatchStatus.UPDATED : BatchStatus.METADATA_ONLY, info, status));
                processed++;
                
            } catch (Exception e) {
                System.out.println("failed: " + describeFailure(e));
                if (System.getenv("RETROMOD_DEBUG") != null) e.printStackTrace();
                entries.add(new BatchEntry(modFile.toPath(), null, BatchStatus.FAILED, info,
                        describeFailure(e)));
                failed++;
            } finally {
                if (admitted != null) admitted.close();
            }
        }
        // Each mod's start reports the one before it, so only the last is left.
        com.retromod.mixin.MixinShadowGate.finishMod();
        
        System.out.println();
        System.out.printf("Summary: %d processed, %d skipped, %d failed%n", processed, skipped, failed);
        if (failed > 0 && System.getenv("RETROMOD_DEBUG") == null) {
            System.out.println("Set RETROMOD_DEBUG=1 to print the stack trace of each failure.");
        }
        System.out.printf("Total time: %d ms (avg: %d ms/mod)%n", 
            totalTime, processed > 0 ? totalTime / processed : 0);
        return new BatchResult(outputFolder, entries);
    }

    /** A failure for the console: its type and message, since some exceptions carry no message. */
    static String describeFailure(Throwable e) {
        String message = e.getMessage();
        String type = e.getClass().getSimpleName();
        return message == null || message.isBlank() ? type : type + ": " + message;
    }

    /** Whether a Fabric or Quilt jar with no Minecraft version is already built for the target, by its classes. */
    static boolean builtForTargetByEvidence(ModVersionInfo info, Path jar) {
        String loader = info.modLoaderType();
        return ("fabric".equalsIgnoreCase(loader) || "quilt".equalsIgnoreCase(loader))
                && com.retromod.core.UnversionedJarEvidence.isBuiltForHost(jar, TARGET_MC_VERSION);
    }

    static boolean isUnknownSourceVersion(String sourceVersion) {
        return sourceVersion == null || sourceVersion.isBlank()
                || sourceVersion.contains("$")
                || hasControlCharacter(sourceVersion)
                || !DOTTED_NUMBER.matcher(sourceVersion).find();
    }

    /**
     * Whether a version carries a line terminator or other control character.
     *
     * <p>Checked explicitly because the version is written into a jar manifest, where a line
     * terminator starts a new header. This used to be an accident of the previous regex, which
     * could not match across a newline and so reported such a version as unknown. That regex was
     * replaced because it backtracked quadratically, so the guard it was providing is stated here
     * instead of depending on the matcher's line handling.
     */
    private static boolean hasControlCharacter(String version) {
        for (int i = 0; i < version.length(); i++) {
            if (Character.isISOControl(version.charAt(i))) return true;
        }
        return false;
    }
    
    /** Show API differences between two versions. */
    private static void diffCommand(String[] args) throws Exception {
        if (args.length < 3) {
            System.err.println("Usage: diff <loader> <version1> <version2>");
            System.err.println("Example: diff fabric 1.21.8 1.21.9");
            System.exit(1);
        }
        
        String loader = args[1];
        String v1 = args[2];
        String v2 = args.length > 3 ? args[3] : TARGET_MC_VERSION;
        
        System.out.println("API differences: " + loader + " " + v1 + " -> " + v2);

        List<VersionShim> chain = shimRegistry.findShimChain(loader, v1, v2);

        if (chain.isEmpty()) {
            System.out.println("No shim data available for this transition.");
            return;
        }
        
        for (StepChanges step : registerByStep(RetromodTransformer.getInstance(), chain)) {
            System.out.println();
            System.out.println(step.shim().getShimName());
            
            System.out.println("Method redirects: " + step.methods().size());
            System.out.println("Class redirects: " + step.classes().size());
            
            String[] shimClasses = step.shim().getShimClasses();
            if (shimClasses.length > 0) {
                System.out.println("Embedded classes:");
                for (String cls : shimClasses) {
                    System.out.println("  - " + cls);
                }
            }
        }
    }

    /** What one chain step registered beyond the steps before it. */
    record StepChanges(VersionShim shim, Map<String, String> classes,
            Map<RetromodTransformer.MethodKey, RetromodTransformer.MethodTarget> methods) {}

    /** Registers each shim in order and keeps only the redirects that shim added or retargeted. */
    static List<StepChanges> registerByStep(RetromodTransformer transformer, List<VersionShim> chain) {
        List<StepChanges> steps = new ArrayList<>();
        for (VersionShim shim : chain) {
            // The transformer already holds startup and earlier-step entries, so compare against a copy.
            Map<String, String> classesBefore = new HashMap<>(transformer.getClassRedirects());
            Map<RetromodTransformer.MethodKey, RetromodTransformer.MethodTarget> methodsBefore =
                    new HashMap<>(transformer.getMethodRedirects());
            shim.registerRedirects(transformer);
            steps.add(new StepChanges(shim,
                    changedEntries(classesBefore, transformer.getClassRedirects()),
                    changedEntries(methodsBefore, transformer.getMethodRedirects())));
        }
        return steps;
    }

    /** Entries that are new, or that now point somewhere else. */
    private static <K, V> Map<K, V> changedEntries(Map<K, V> before, Map<K, V> after) {
        Map<K, V> changed = new LinkedHashMap<>();
        after.forEach((key, value) -> {
            if (!value.equals(before.get(key))) changed.put(key, value);
        });
        return changed;
    }

    /** Distinct class and method keys the whole chain changed, each counted once. */
    record ChainTotals(int classes, int methods) {
        static ChainTotals of(List<StepChanges> steps) {
            Set<String> classes = new HashSet<>();
            Set<RetromodTransformer.MethodKey> methods = new HashSet<>();
            for (StepChanges step : steps) {
                classes.addAll(step.classes().keySet());
                methods.addAll(step.methods().keySet());
            }
            return new ChainTotals(classes.size(), methods.size());
        }
    }
    
    /** Manage API archives. */
    private static void archiveCommand(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("Usage: archive <action> [options]");
            System.err.println("Actions:");
            System.err.println("  download <loader> <version>  - Download an API archive");
            System.err.println("  list                         - List cached archives");
            System.err.println("  preload                      - Download all known archives");
            System.err.println("  clear                        - Clear archive cache");
            System.exit(1);
        }
        
        String action = args[1].toLowerCase();
        
        switch (action) {
            case "download" -> {
                if (args.length < 4) {
                    System.err.println("Usage: archive download <loader> <version> [--yes]");
                    System.exit(1);
                }
                String loader = args[2];
                String version = args[3];
                boolean autoYes = args.length > 4 && "--yes".equalsIgnoreCase(args[4]);

                // Prompt before any network traffic; see ApiArchiveManager for the policy.
                boolean downloaded = archiveManager.downloadArchiveWithUserConsent(
                    loader, version,
                    () -> promptForDownloadConsent(loader, version, autoYes));
                if (downloaded) {
                    System.out.println("Download complete");
                } else {
                    System.out.println("Skipped: no download was made.");
                }
            }
            case "list" -> {
                System.out.println("Cached archives:");
                var stats = archiveManager.getCacheStats();
                if (stats.isEmpty()) {
                    System.out.println("  (none)");
                } else {
                    for (var entry : stats.entrySet()) {
                        System.out.printf("  %s: %d classes%n", entry.getKey(), entry.getValue());
                    }
                }
            }
            case "preload" -> {
                boolean autoYes = args.length > 2 && "--yes".equalsIgnoreCase(args[2]);
                archiveManager.preloadAllArchives(() -> promptForPreloadConsent(autoYes)).join();
                System.out.println("Archive preload finished");
            }
            case "clear" -> {
                archiveManager.clearCache();
                System.out.println("Archive cache cleared");
            }
            default -> System.err.println("Unknown action: " + action);
        }
    }

    /** Consent prompt for a single archive download; --yes skips it for scripted/CI use. */
    private static boolean promptForDownloadConsent(String loader, String version, boolean autoYes) {
        System.out.println();
        System.out.println("Retromod needs to download one API archive.");
        System.out.println();
        System.out.println("Loader: " + loader);
        System.out.println("Minecraft: " + version);
        System.out.println("Source: the loader's official Maven repository");

        if (autoYes) {
            System.out.println("--yes was provided, continuing without a prompt.");
            return true;
        }

        System.out.print("Proceed with download? [y/N] ");
        try {
            String line = new java.io.BufferedReader(
                new java.io.InputStreamReader(System.in)).readLine();
            return line != null && (line.equalsIgnoreCase("y") || line.equalsIgnoreCase("yes"));
        } catch (java.io.IOException e) {
            System.err.println("Could not read a response, so the download was cancelled.");
            return false;
        }
    }

    /** Consent prompt for the bulk preload action; --yes skips it for scripted/CI use. */
    private static boolean promptForPreloadConsent(boolean autoYes) {
        System.out.println();
        System.out.println("Retromod will download API archives for every known Minecraft version.");
        System.out.println("This is about 22 jars from the loaders' official Maven repositories.");

        if (autoYes) {
            System.out.println("--yes was provided, continuing without a prompt.");
            return true;
        }

        System.out.print("Proceed with preload? [y/N] ");
        try {
            String line = new java.io.BufferedReader(
                new java.io.InputStreamReader(System.in)).readLine();
            return line != null && (line.equalsIgnoreCase("y") || line.equalsIgnoreCase("yes"));
        } catch (java.io.IOException e) {
            System.err.println("Could not read a response, so the download was cancelled.");
            return false;
        }
    }
    
    /** List all registered shims. */
    private static void shimsCommand(String[] args) {
        System.out.println("Registered version shims");
        
        List<VersionShim> allShims = shimRegistry.getAllShims();
        
        String currentLoader = "";
        for (VersionShim shim : allShims) {
            if (!shim.getModLoaderType().equals(currentLoader)) {
                currentLoader = shim.getModLoaderType();
                System.out.println();
                System.out.println(currentLoader);
            }
            System.out.printf("  %s -> %s (%s)%n",
                shim.getSourceVersion(),
                shim.getTargetVersion(),
                shim.getShimName());
        }
        System.out.println();
        System.out.println("Total: " + allShims.size());
    }
    
    /** Transform a JAR file using the configured transformer. */
    private static void transformJar(Path input, Path output,
            RetromodTransformer transformer, ModVersionInfo info) throws Exception {
        // A jar over 1 GB passes the archive check first; one over 25 GB needs --allow-huge-jars.
        try (com.retromod.util.ArchiveLimits.Scope admitted =
                com.retromod.core.ArchiveAdmission.admit(input)) {
            transformAdmittedJar(input, output, transformer, info);
        }
    }

    private static void transformAdmittedJar(Path input, Path output,
            RetromodTransformer transformer, ModVersionInfo info) throws Exception {

        requireDistinctPaths(input, output, "transform output");
        // The loader API runtime registers last for this mod's loader and host.
        com.retromod.loaderapi.LoaderApiRuntime.prepare(transformer,
                new com.retromod.loaderapi.LoaderApiContext(info.modLoaderType(), TARGET_MC_VERSION,
                        com.retromod.loaderapi.LoaderApiContext.TransformPath.CLI_TRANSFORM,
                        info.targetMcVersion()));
        String loaderApiIdentity = com.retromod.loaderapi.LoaderApiRuntime
                .translationIdentity(info.modLoaderType(), TARGET_MC_VERSION);
        Path absoluteOutput = output.toAbsolutePath().normalize();
        Path outputParent = absoluteOutput.getParent();
        if (outputParent == null) {
            throw new IOException("Transform output has no parent directory: " + output);
        }
        Files.createDirectories(outputParent);
        Path tempOutput = Files.createTempFile(outputParent,
                "." + absoluteOutput.getFileName() + ".", ".tmp");

        try {
            try (var inJar = new java.util.jar.JarFile(input.toFile());
                 var streamed = com.retromod.resources.StreamedJarResources.open(input);
                 var outJar = new java.util.jar.JarOutputStream(
                         Files.newOutputStream(tempOutput))) {

            // Offline analogue of the runtime mixin blocklist: neutralize blocklisted mixin
            // handlers / classes that fatally fail on the target MC.
            var mixinStripper = new com.retromod.mixin.MixinCompatibilityTransformer(transformer);
            boolean forgeRefmaps = "forge".equalsIgnoreCase(info.modLoaderType())
                    || "neoforge".equalsIgnoreCase(info.modLoaderType());
            ArchiveRefmapPlan refmapPlan = prepareRefmapPlan(
                    inJar, mixinStripper, forgeRefmaps,
                    com.retromod.core.RetromodVersion.isUnobfuscatedTarget(TARGET_MC_VERSION));
            var nestedArchiveBudget = RetromodTransformer.NestedArchiveBudget.defaults();
            // Fabric applies the wideners its metadata declares under any name, so those are remapped too.
            java.util.Set<String> declaredWideners = declaredWideners(inJar);

            // Forge -> NeoForge toml promotion: on a NeoForge target (real host or the offline
            // --target-loader neoforge override) a Forge mod's META-INF/mods.toml must be renamed
            // to neoforge.mods.toml (NeoForge 1.20.2+ skips a jar that only has mods.toml). Only
            // when mods.toml describes the code: a neoforge.mods.toml left beside Forge metadata
            // and Forge's @Mod is dropped for it. Mirrors ForgeModTransformer.promoteToNeoForgeToml,
            // done at the CLI entry-writing boundary.
            boolean promoteToml = com.retromod.util.McReflect.isNeoForge()
                    && !com.retromod.core.RetromodVersion.mcVersionExceeds("1.20.2", TARGET_MC_VERSION)
                    && com.retromod.core.ForgeTomlChoice.FORGE_TOML.equals(
                            com.retromod.core.ForgeTomlChoice.metadataEntry(inJar));
            // The manifest's mixin configs, which the written neoforge.mods.toml lists where the host ignores the manifest.
            var manifestMixinConfigs = com.retromod.core.TomlMixinConfigs.fromManifest(inJar.getManifest());

            List<String> inputEntryNames = new ArrayList<>();
            for (var scan = inJar.entries(); scan.hasMoreElements()
                    && inputEntryNames.size() <= MAX_ARCHIVE_ENTRY_COUNT; ) {
                inputEntryNames.add(scan.nextElement().getName());
            }
            // Decided for the whole jar before any class is written or served to the hierarchy,
            // as the runtime renames its extracted classes before its class pass.
            java.util.List<byte[]> classBytesForEquipment = new java.util.ArrayList<>();
            for (String name : inputEntryNames) {
                if (!name.endsWith(".class")) continue;
                try (var in = inJar.getInputStream(inJar.getJarEntry(name))) {
                    classBytesForEquipment.add(com.retromod.util.ZipSecurity.safeReadAllBytes(in));
                }
            }
            var typeRenames = com.retromod.core.LegacyJarTypeRenames.forJar(
                    transformer, classBytesForEquipment);
            // Handlers another class of the mod calls or references, which the subscriber guard keeps.
            java.util.Set<String> handlerReferences = com.retromod.shim.forge.NeoForgeAutoSubscriberGuard
                    .methodsReferencedAcrossClasses(classBytesForEquipment);

            // The hierarchy also reads the jars it bundles, as the runtime class pass does.
            try (var hierarchyScope = transformer.pushJarClassBytesProvider(com.retromod.core.BundledJarClasses.attach(
                    typeRenames.over(name -> {
                var classEntry = inJar.getJarEntry(name + ".class");
                if (classEntry == null) return null;
                try (var classInput = inJar.getInputStream(classEntry)) {
                    return com.retromod.util.ZipSecurity.safeReadAllBytes(classInput);
                } catch (IOException e) {
                    return null;
                }
            }), com.retromod.core.BundledJarClasses.fromJar(inJar)))) {
            var entries = inJar.entries();
            // Aggregate decompression cap: the per-entry safeReadAllBytes below bounds MEMORY, but a
            // high-entry-count jar could still force hundreds of GB of inflate/deflate work (CPU DoS).
            // The runtime extractJar paths cap the total; match that here for the offline path.
            long totalRead = 0;
            long maxTotalRead = com.retromod.util.ArchiveLimits.maxTotalBytes();
            // Translated classes stay in memory until the resource steps run, so their total is capped.
            var classBytes = new com.retromod.util.ArchiveLimits.ClassBytes(String.valueOf(input.getFileName()));
            int totalEntries = 0;
            Set<String> outputEntryNames = new HashSet<>();
            Map<String, String> manifestStamps = manifestStamps(inJar, input, info, loaderApiIdentity);
            // A Forge-family jar without a manifest gets one, written first as jar readers expect.
            if (inJar.getEntry(java.util.jar.JarFile.MANIFEST_NAME) == null
                    && manifestStamps.containsKey(com.retromod.inplace.TranslatedJarMarkers.TRANSFORMED)) {
                var manifest = new java.util.jar.Manifest();
                manifest.getMainAttributes().put(java.util.jar.Attributes.Name.MANIFEST_VERSION, "1.0");
                manifestStamps.forEach(manifest.getMainAttributes()::putValue);
                outputEntryNames.add(com.retromod.util.ZipSecurity.canonicalEntryName(
                        java.util.jar.JarFile.MANIFEST_NAME));
                outJar.putNextEntry(new java.util.jar.JarEntry(java.util.jar.JarFile.MANIFEST_NAME));
                manifest.write(outJar);
                outJar.closeEntry();
            }
            // Plain resources are held back and migrated together after the loop, by the same
            // converters the runtime loaders run on an extracted mod. They read the classes as
            // written, as the runtime converters read the extracted classes after the transform.
            var resources = new com.retromod.resources.MapResourceTree();
            Map<String, byte[]> writtenClasses = new java.util.LinkedHashMap<>();
            Map<String, byte[]> heldRefmaps = new java.util.LinkedHashMap<>();
            Map<String, byte[]> companions = new java.util.LinkedHashMap<>();
            // A pre-1.19 mod that listens for BiomeLoadingEvent gets a biome modifier that posts it again.
            var biomeWiring = com.retromod.shim.forge.LegacyBiomeLoadingBridge
                    .forJar(transformer, classBytesForEquipment);
            // Calls that bridges add to the @Mod constructors, decided from the whole jar as on the runtime path.
            var constructorHooks = com.retromod.shim.forge.ModConstructorHooks
                    .forJar(transformer, classBytesForEquipment);
            // A block filled into a static field of one class can be registered by another.
            var jarRegistryIds = transformer.indexJarRegistryIds(classBytesForEquipment);
            classBytesForEquipment = null;
            try (var registryIdScope = transformer.pushJarRegistryIds(jarRegistryIds);
                 // A final host method the jar's own access transformer or widener opens can still be overridden.
                 var openedFinals = transformer.pushJarOpenedFinals(
                         com.retromod.shim.common.OpenedFinalMethods.read(inJar, TARGET_MC_VERSION))) {
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement();
                if (++totalEntries > MAX_ARCHIVE_ENTRY_COUNT) {
                    throw new IOException("mod jar contains more than "
                            + MAX_ARCHIVE_ENTRY_COUNT + " entries: " + input);
                }
                // Held back until every class is written, so an entry can follow its repaired handler.
                if (!entry.isDirectory() && isRefmapEntry(entry.getName())) {
                    try (var is = inJar.getInputStream(entry)) {
                        byte[] data = com.retromod.util.ZipSecurity.safeReadAllBytes(is);
                        totalRead += data.length;
                        if (totalRead > maxTotalRead) throw totalExceeded(input, maxTotalRead);
                        heldRefmaps.put(entry.getName(),
                                refmapPlan.resources().getOrDefault(entry.getName(), data));
                    }
                    continue;
                }
                // Held back for the resource migration after the loop, under the same size cap.
                if (!entry.isDirectory() && com.retromod.resources.ModResourceMigrations.isMigratedResource(entry.getName())
                        && !declaredWideners.contains(entry.getName())) {
                    if (resources.exists(entry.getName())) {
                        throw new IOException("mod jar contains entries that resolve to the same "
                                + "output path: " + entry.getName());
                    }
                    // A large jar's assets and data stay in it and are read only when a step asks.
                    if (com.retromod.resources.StreamedJarResources.streams(entry.getName(), entry.getSize())) {
                        streamed.add(entry.getName());
                        totalRead += entry.getSize();
                        if (totalRead > maxTotalRead) throw totalExceeded(input, maxTotalRead);
                        continue;
                    }
                    try (var is = inJar.getInputStream(entry)) {
                        byte[] data = com.retromod.util.ZipSecurity.safeReadAllBytes(is);
                        totalRead += data.length;
                        if (totalRead > maxTotalRead) throw totalExceeded(input, maxTotalRead);
                        resources.write(entry.getName(), data);
                    }
                    continue;
                }

                // The promoted mods.toml takes the leftover's name, so the leftover is not written.
                if (promoteToml && "META-INF/neoforge.mods.toml".equals(entry.getName())) continue;
                // NeoForge's own module owns Mixin's synthetic package, so a copy here stops the game at boot.
                if (com.retromod.core.ForgeModTransformer.dropsMixinSyntheticEntry(entry.getName(), TARGET_MC_VERSION)) {
                    continue;
                }

                // Decide the output entry name up front so a promoted mods.toml lands under its
                // NeoForge filename. safeEntryName throws on path-traversal patterns.
                String outName = entry.getName();
                if (promoteToml && "META-INF/mods.toml".equals(entry.getName())) {
                    outName = "META-INF/neoforge.mods.toml";
                }
                String safeOutName = com.retromod.util.ZipSecurity.safeEntryName(outName);
                String canonicalOutName = com.retromod.util.ZipSecurity
                        .canonicalEntryName(safeOutName);
                // A merged fat jar repeats folder entries, which carry no content.
                if (!com.retromod.util.ZipSecurity.firstSighting(outputEntryNames, canonicalOutName, entry.isDirectory(),
                        () -> "mod jar contains entries that resolve to the same output path: " + safeOutName)) {
                    continue;
                }
                outJar.putNextEntry(new java.util.jar.JarEntry(safeOutName));

                if (!entry.isDirectory() && streamsUnchanged(entry, declaredWideners)) {
                    // Too large to hold in memory, and copied as it is anyway.
                    try (var is = inJar.getInputStream(entry)) {
                        totalRead += com.retromod.util.ZipSecurity.copyBounded(is, outJar,
                                Math.max(0, maxTotalRead - totalRead), entry.getName());
                    }
                    if (totalRead > maxTotalRead) throw totalExceeded(input, maxTotalRead);
                } else if (!entry.isDirectory()) {
                    try (var is = inJar.getInputStream(entry)) {
                        // Trust bytes read, not the size declared by the zip entry. A class file is
                        // capped far lower than a resource.
                        byte[] data = com.retromod.util.ZipSecurity.safeReadAllBytes(is,
                                entry.getName().endsWith(".class")
                                        ? com.retromod.util.ZipSecurity.MAX_CLASS_ENTRY_SIZE
                                        : com.retromod.util.ZipSecurity.DEFAULT_MAX_ENTRY_SIZE);
                        totalRead += data.length;
                        if (totalRead > maxTotalRead) throw totalExceeded(input, maxTotalRead);
                        classBytes.add(entry.getName(), data.length);

                        if (entry.getName().endsWith(".class")) {
                            data = typeRenames.apply(data);
                            data = mixinStripper.transformMixinClass(data);
                            if (shouldTransformClass(entry.getName(), info)) {
                                // Mojang-named jars need GUI migration before the owner redirect.
                                if (com.retromod.shim.common.Gui2DTransformMigration.appliesOnHost(TARGET_MC_VERSION)) {
                                    data = com.retromod.shim.common.Gui2DTransformMigration.migrate(data);
                                }
                                data = transformer.transformClass(data, entry.getName());
                                // Fabric only matches after its intermediary names are remapped.
                                if (com.retromod.core.RetromodVersion.isUnobfuscatedTarget(TARGET_MC_VERSION)) {
                                    data = com.retromod.shim.common.Gui2DTransformMigration.migrate(data);
                                }
                            }
                            // The member bridges and ValueIO matching need the Mojang
                            // descriptors produced above.
                            data = mixinStripper.applyPostRemapRepairs(
                                    data, refmapPlan.repairs());
                            // Before the subscriber strip below, as on the runtime path.
                            if (constructorHooks != null) data = constructorHooks.apply(data);
                            // These helpers inspect the class and ignore unrelated versions. A
                            // one-handler subscriber's companion is written after the loop.
                            String owner = entry.getName().substring(0, entry.getName().length() - ".class".length());
                            data = com.retromod.shim.forge.ForgeEventBusSynthetics.stripLenientAutoSubscriber(data,
                                    (name, bytes) -> {
                                        if (name.equals(com.retromod.shim.forge.ForgeEventBusSynthetics
                                                .companionName(owner))) companions.put(name, bytes);
                                    });
                            data = com.retromod.shim.forge.NeoForgeAutoSubscriberGuard
                                    .apply(data, name -> false, handlerReferences::contains);
                            data = com.retromod.shim.forge.LegacyTradeBridge.watchHandlers(data);
                            data = com.retromod.shim.forge.LegacyWorldgenBridge.guardOverworldInjection(data);
                            data = com.retromod.shim.forge.Forge1122LifecycleSynthetics
                                    .upgradeLegacyModClass(data);
                            data = com.retromod.shim.common.LegacyAbstractButtonBridge
                                    .apply(data, TARGET_MC_VERSION);
                            // Last, as on the Forge runtime path, so the registration call is
                            // added to the finished constructor.
                            if (biomeWiring != null) data = biomeWiring.wireClass(data);
                            writtenClasses.put(entry.getName(), data);
                        } else if (!manifestStamps.isEmpty()
                                && entry.getName().equals("META-INF/MANIFEST.MF")) {
                            data = withManifestAttributes(data, manifestStamps);
                        } else if (entry.getName().equals("fabric.mod.json")) {
                            data = relaxFabricModDependencies(data);
                        } else if (entry.getName().equals("quilt.mod.json")) {
                            data = QuiltMetadataCompat.updateMinecraftVersion(
                                    data, TARGET_MC_VERSION);
                        } else if (entry.getName().equals("META-INF/mods.toml") ||
                                   entry.getName().equals("META-INF/neoforge.mods.toml")) {
                            data = relaxNeoForgeDependencies(data);
                            if (promoteToml && entry.getName().equals("META-INF/mods.toml")) {
                                // repoint the mandatory `forge` loader dep at `neoforge` and relax
                                // the loaderVersion, as the runtime promotion does.
                                data = com.retromod.core.ForgeModTransformer
                                        .promoteTomlContentForNeoForge(new String(data,
                                                java.nio.charset.StandardCharsets.UTF_8))
                                        .getBytes(java.nio.charset.StandardCharsets.UTF_8);
                            }
                            if (promoteToml || entry.getName().equals("META-INF/neoforge.mods.toml")) {
                                // Only configs this jar ships: FML stops on a config another mod lists too.
                                data = com.retromod.core.TomlMixinConfigs.withConfigs(data, manifestMixinConfigs,
                                        config -> inJar.getEntry(config) != null, TARGET_MC_VERSION, promoteToml,
                                        transformer.getModSourceVersion());
                            }
                        } else if (entry.getName().endsWith(".mixins.json") ||
                                   entry.getName().endsWith("mixin.json") ||
                                   (entry.getName().contains("mixin") && entry.getName().endsWith(".json"))) {
                            // make mixin configs non-fatal so @Accessor/@Invoker on removed fields don't crash
                            data = makeMixinConfigNonFatal(data);
                        } else if (com.retromod.core.AccessWidenerRemapper.isWidener(entry.getName(), declaredWideners)
                                   && com.retromod.core.RetromodVersion.isUnobfuscatedTarget(TARGET_MC_VERSION)) {
                            // 26.1+ runs the OFFICIAL namespace; an intermediary access widener /
                            // classTweaker is rejected by Fabric's classTweaker reader at load (before
                            // any mixin/mod construction, so no crash-report - the game just dies).
                            // Remap it to official, matching the runtime FabricModTransformer path.
                            data = com.retromod.core.AccessWidenerRemapper.remapToOfficial(
                                    new String(data, java.nio.charset.StandardCharsets.UTF_8),
                                    com.retromod.mapping.IntermediaryToMojangMapper.getInstance())
                                    .getBytes(java.nio.charset.StandardCharsets.UTF_8);
                        } else if (entry.getName().equals("META-INF/accesstransformer.cfg")) {
                            data = com.retromod.core.ForgeModTransformer.prepareAccessTransformer(
                                    new String(data, java.nio.charset.StandardCharsets.UTF_8), TARGET_MC_VERSION)
                                    .getBytes(java.nio.charset.StandardCharsets.UTF_8);
                        } else if ((entry.getName().startsWith("META-INF/jars/")        // Fabric JiJ
                                    || entry.getName().startsWith("META-INF/jarjar/"))  // NeoForge/Forge JiJ
                                   && entry.getName().endsWith(".jar")) {
                            // a mod that registers content through a JiJ'd library (#71) needs
                            // the nested jar transformed too
                            String nestedKey = input.getFileName() + "!/" + entry.getName();
                            data = transformNestedJar(data, 1, forgeRefmaps,
                                    nestedArchiveBudget, nestedKey);
                        }

                        outJar.write(data);
                    }
                }

                outJar.closeEntry();
            }

            // Companions of one-handler event subscribers, as the runtime writes them before its embed.
            for (var companion : companions.entrySet()) {
                String companionEntry = companion.getKey() + ".class";
                if (inJar.getEntry(companionEntry) != null || !outputEntryNames.add(
                        com.retromod.util.ZipSecurity.canonicalEntryName(companionEntry))) {
                    System.err.println("Retromod: " + input.getFileName() + " already has " + companionEntry
                            + ", so the event handler it would hook will not run on EventBus 7");
                    continue;
                }
                outJar.putNextEntry(new java.util.jar.JarEntry(companionEntry));
                outJar.write(companion.getValue());
                outJar.closeEntry();
                writtenClasses.put(companionEntry, companion.getValue());
            }

            for (var refmap : heldRefmaps.entrySet()) {
                String refmapName = com.retromod.util.ZipSecurity.safeEntryName(refmap.getKey());
                if (!outputEntryNames.add(com.retromod.util.ZipSecurity.canonicalEntryName(refmapName))) {
                    throw new IOException("mod jar contains entries that resolve to the same "
                            + "output path: " + refmapName);
                }
                outJar.putNextEntry(new java.util.jar.JarEntry(refmapName));
                outJar.write(retargetRefmap(refmap.getValue(), writtenClasses, transformer));
                outJar.closeEntry();
            }

            // The biome modifier entry is data, so it goes through the migration with the rest.
            if (biomeWiring != null) {
                for (var biomeEntry : biomeWiring.dataEntries().entrySet()) {
                    resources.write(biomeEntry.getKey(), biomeEntry.getValue());
                }
            }
            // The source version comes from the input jar, which still holds the original metadata.
            var resourceContext = com.retromod.resources.MigrationContext.builder(TARGET_MC_VERSION)
                    .source(com.retromod.resources.SourceVersionResolver.inspect(input))
                    .targetLoader(com.retromod.resources.MigrationContext.Loader
                            .forTransform(info.modLoaderType()))
                    .equipmentAssets(com.retromod.shim.common.LegacyEquipmentBridge
                            .isRegistered(transformer))
                    .classes(writtenClasses.keySet(), writtenClasses::get)
                    .build();
            com.retromod.resources.ModResourceMigrations.standard().run(
                    streamed.isEmpty() ? resources : streamed.over(resources), resourceContext);
            writeResources(outJar, resources, outputEntryNames);
            // The files that stayed in the source jar, streamed as they are.
            for (String name : streamed.remaining(resources::exists)) {
                if (!outputEntryNames.add(name)) {
                    throw new IOException("mod jar contains entries that resolve to the same "
                            + "output path: " + name);
                }
                outJar.putNextEntry(new java.util.jar.JarEntry(name));
                streamed.copy(name, outJar);
                outJar.closeEntry();
            }
            }
            }
            }

            // An old mixin hook on a method the host moved goes into a new mixin of the mod's own, as on the runtime paths.
            com.retromod.mixin.MixinRelocations.applyToJar(tempOutput, transformer);
            // Last, a reference the host still lacks goes to Retromod's rebuilt old-shape member, which the embed then copies in.
            com.retromod.core.OldShapeRelink.applyToJar(tempOutput, transformer, info.modLoaderType(), TARGET_MC_VERSION);
            // A class extending or implementing a type the host sealed since gets a widener entry, as on the Fabric runtime path.
            com.retromod.core.SealedSupertypeUnsealer.applyToJar(tempOutput, TARGET_MC_VERSION,
                    com.retromod.core.SealedSupertypeUnsealer.offlineHost(transformer.getFuzzyResolver()));
            JarSignatureSanitizer.sanitizeJar(tempOutput);

            // Opening the completed archive catches a missing central directory before it can
            // replace a good destination. The source and any existing output stay untouched on
            // every failure before this point.
            try (var ignored = new java.util.jar.JarFile(tempOutput.toFile())) {
                // Validation happens in the constructor.
            }
            moveReplacing(tempOutput, absoluteOutput);
        } finally {
            Files.deleteIfExists(tempOutput);
        }
    }

    /**
     * Logs the Fabric API references the host lacks in a translated jar and the jars it nests, once
     * its synthetics are embedded, so it reads the jar that ships. It never fails the transform.
     */
    private static void reportMissingFabricApi(Path jar, Path input, ModVersionInfo info) {
        if (com.retromod.loaderapi.LoaderApiRuntime.translationIdentity(info.modLoaderType(),
                TARGET_MC_VERSION) == null) {
            return;
        }
        try {
            // The check reads the whole jar into memory, so a very large one is left out.
            if (Files.size(jar) > com.retromod.util.ZipSecurity.DEFAULT_MAX_ENTRY_SIZE) return;
            com.retromod.loaderapi.fabric.v26.FabricApiLinkCheck.reportJar(Files.readAllBytes(jar),
                    input.getFileName().toString(), TARGET_MC_VERSION);
        } catch (IOException | RuntimeException e) {
            System.err.println("Could not check Fabric API references of " + input.getFileName() + ": "
                    + e.getMessage());
        }
    }

    /** The main manifest keys {@code transformJar} adds: the loader API identity and the output stamps. */
    private static Map<String, String> manifestStamps(java.util.jar.JarFile inJar, Path input,
            ModVersionInfo info, String loaderApiIdentity) {
        Map<String, String> stamps = new java.util.LinkedHashMap<>();
        if (loaderApiIdentity != null) {
            stamps.put(com.retromod.loaderapi.LoaderApiRuntime.MANIFEST_ATTRIBUTE, loaderApiIdentity);
        }
        // In-place loading leaves a stamped Forge-family jar alone instead of translating it again.
        // A jar with only mcmod.info stays unstamped, because the in-game pass writes its toml.
        boolean forgeFamily = "forge".equalsIgnoreCase(info.modLoaderType())
                || "neoforge".equalsIgnoreCase(info.modLoaderType());
        boolean hasToml = inJar.getEntry("META-INF/mods.toml") != null
                || inJar.getEntry("META-INF/neoforge.mods.toml") != null;
        if (forgeFamily && hasToml) {
            stamps.put(com.retromod.inplace.TranslatedJarMarkers.TRANSFORMED, "true");
            stamps.put(com.retromod.inplace.TranslatedJarMarkers.TARGET_VERSION,
                    com.retromod.util.ZipSecurity.sanitizeManifestValue(TARGET_MC_VERSION));
            stamps.put("Retromod-Original-Jar", com.retromod.util.ZipSecurity
                    .sanitizeManifestValue(input.getFileName().toString()));
        }
        return stamps;
    }

    /** The manifest bytes with these main attributes added or replaced. */
    static byte[] withManifestAttributes(byte[] manifestBytes, Map<String, String> attributes)
            throws IOException {
        var manifest = new java.util.jar.Manifest(new java.io.ByteArrayInputStream(manifestBytes));
        attributes.forEach(manifest.getMainAttributes()::putValue);
        var out = new java.io.ByteArrayOutputStream();
        manifest.write(out);
        return out.toByteArray();
    }

    static void requireDistinctPaths(Path input, Path output, String outputDescription)
            throws IOException {
        Path normalizedInput = input.toAbsolutePath().normalize();
        Path normalizedOutput = output.toAbsolutePath().normalize();
        boolean same = normalizedInput.equals(normalizedOutput);
        if (!same && Files.exists(input) && Files.exists(output)) {
            same = Files.isSameFile(input, output);
        }
        if (same) {
            throw new IllegalArgumentException(outputDescription
                    + " must differ from the input path: " + output);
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

    /** Run verification if --verify is present or verify_transforms config is on. */
    private static void verifyIfRequested(Path outputJar, String modName, String[] args) {
        boolean verify = TransformVerifier.isEnabled();
        for (String arg : args) {
            if ("--verify".equals(arg)) { verify = true; break; }
        }
        if (!verify) return;

        com.retromod.core.verify.McSymbolIndex targetIndex = null;
        var resolver = RetromodTransformer.getInstance().getFuzzyResolver();
        if (resolver != null && resolver.isIndexed()) {
            targetIndex = new com.retromod.core.verify.FuzzyBackedSymbolIndex(
                    resolver, TARGET_MC_VERSION);
        }
        var result = TransformVerifier.verifyAndReport(
                outputJar, modName, TARGET_MC_VERSION, targetIndex);
        if (result.passed()) {
            System.out.println("Verification passed.");
        } else {
            System.out.println("Verification found " + result.issueCount() + " issue(s).");
            for (var issue : result.issues()) {
                System.out.println("  - " + issue.toReadableString(TARGET_MC_VERSION));
            }
        }
    }

    /** Relax version constraints in fabric.mod.json so the mod can load on the target MC version. */
    private static byte[] relaxFabricModDependencies(byte[] jsonData) {
        try {
            jsonData = FabricMetadataCompat.migrateLegacyFabricApiDependency(jsonData);
            // A Java pin such as "21" refuses the newer Java the target needs.
            jsonData = FabricMetadataCompat.openJavaDependency(jsonData);
            String json = new String(jsonData, java.nio.charset.StandardCharsets.UTF_8);

            // string-level edits: minecraft -> "*", fabricloader -> permissive minimum,
            // fabric-api submodules -> "*"
            json = json.replaceAll(
                "(\"minecraft\"\\s*:\\s*)(?:\"[^\"]*\"|\\[[^\\]]*\\]|\\{[^}]*\\})",
                "$1\"*\""
            );

            // The loader floor stays the mod's own; see keepLoaderFloor below.

            json = json.replaceAll(
                "(\"fabric-[a-z-]+(?:-v[0-9]+)?\"\\s*:\\s*)\"(?:>=)?[0-9][^\"]*\"",
                "$1\"*\""
            );

            // Fabric Loader sets the mod's Mixin compatibility from this floor, so it is kept.
            return com.retromod.core.FabricMetadataCompat.keepLoaderFloor(
                    json.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                    com.retromod.core.FabricMetadataCompat.loaderCeiling(TARGET_MC_VERSION));
        } catch (Exception e) {
            return jsonData;
        }
    }

    /**
     * Make a mixin config non-fatal ("required": false, "injectors":{"defaultRequire":0}) so
     * @Accessor/@Invoker targeting removed fields/methods don't crash the game.
     */
    private static byte[] makeMixinConfigNonFatal(byte[] jsonData) {
        try {
            JsonSecurity.validate(jsonData, JsonSecurity.DEFAULT_MAX_BYTES,
                    JsonSecurity.DEFAULT_MAX_DEPTH, "Mixin config JSON");
            String json = new String(jsonData, java.nio.charset.StandardCharsets.UTF_8);
            com.google.gson.JsonObject root = com.google.gson.JsonParser.parseString(json).getAsJsonObject();

            // only mixin configs have a "package" key
            if (!root.has("package")) return jsonData;

            root.addProperty("required", false);

            com.google.gson.JsonObject injectors = root.has("injectors") && root.get("injectors").isJsonObject()
                ? root.getAsJsonObject("injectors")
                : new com.google.gson.JsonObject();
            injectors.addProperty("defaultRequire", 0);
            root.add("injectors", injectors);

            com.google.gson.Gson gson = new com.google.gson.GsonBuilder()
                .setPrettyPrinting().disableHtmlEscaping().create();
            return gson.toJson(root).getBytes(java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) {
            return jsonData;
        }
    }

    private static final long MAX_REFMAP_SCAN_BYTES = 64L * 1024 * 1024;
    private static final int MAX_REFMAP_FILES = 4_096;

    /** Refmap output and handler facts prepared before any class in one archive is transformed. */
    private record ArchiveRefmapPlan(
            com.retromod.mixin.MixinRefmapRepairIndex repairs,
            Map<String, byte[]> resources) {
        private ArchiveRefmapPlan {
            repairs = repairs == null
                    ? com.retromod.mixin.MixinRefmapRepairIndex.empty() : repairs;
            resources = Map.copyOf(resources);
        }
    }

    private record RemappedRefmap(byte[] bytes,
            com.retromod.mixin.MixinRefmapRepairIndex repairs) {}

    /** Writes the migrated resources after the streamed entries, refusing a duplicate path. */
    private static void writeResources(java.util.jar.JarOutputStream out,
            com.retromod.resources.MapResourceTree resources, Set<String> outputEntryNames)
            throws IOException {
        for (var resource : resources.entries().entrySet()) {
            String outputName = com.retromod.util.ZipSecurity.safeEntryName(resource.getKey());
            String canonicalName = com.retromod.util.ZipSecurity.canonicalEntryName(outputName);
            if (!outputEntryNames.add(canonicalName)) {
                throw new IOException("mod jar contains entries that resolve to the same "
                        + "output path: " + outputName);
            }
            out.putNextEntry(new java.util.jar.JarEntry(outputName));
            out.write(resource.getValue());
            out.closeEntry();
        }
    }

    /**
     * Whether the loop copies this entry unchanged and it is too large to hold in memory, so it is
     * streamed. Every entry kind the loop rewrites stays in memory, where its usual limit applies.
     */
    private static boolean streamsUnchanged(java.util.jar.JarEntry entry, Set<String> declaredWideners) {
        // The same rule the game's unpacking loops use, plus the wideners fabric.mod.json names.
        String name = entry.getName();
        if (com.retromod.core.AccessWidenerRemapper.isWidener(name, declaredWideners)) return false;
        return com.retromod.resources.StreamedJarResources.copiedUnchanged(name, entry.getSize());
    }

    /** The error for a jar that unpacks past its limit, naming the jar and the limit. */
    private static IOException totalExceeded(Path input, long limit) {
        return new IOException(input.getFileName() + " unpacks to more than "
                + com.retromod.util.ArchiveCheck.humanBytes(limit) + ". It may be a zip bomb, or a jar "
                + "that declared smaller sizes than it holds. Retromod stopped reading it.");
    }

    private static boolean isRefmapEntry(String name) {
        if (name == null) return false;
        String lower = name.toLowerCase(java.util.Locale.ROOT);
        return lower.endsWith(".json") && lower.contains("refmap");
    }

    /** A planned refmap whose stale handler targets follow the classes as written, by entry name. */
    private static byte[] retargetRefmap(byte[] refmap, Map<String, byte[]> writtenClasses,
            RetromodTransformer transformer) {
        String json = new String(refmap, java.nio.charset.StandardCharsets.UTF_8);
        String retargeted = com.retromod.mixin.MixinRefmapTargetRepair.apply(json,
                name -> writtenClasses.get(name + ".class"), transformer.getFuzzyResolver());
        return retargeted.equals(json) ? refmap : retargeted.getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    private static ArchiveRefmapPlan prepareRefmapPlan(
            java.util.jar.JarFile jar,
            com.retromod.mixin.MixinCompatibilityTransformer mixins,
            boolean forgeRefmaps, boolean official) throws IOException {
        var repairs = com.retromod.mixin.MixinRefmapRepairIndex.empty();
        Map<String, byte[]> resources = new LinkedHashMap<>();
        Set<String> entryNames = new HashSet<>();
        long totalBytes = 0;
        int files = 0;
        var entries = jar.entries();
        while (entries.hasMoreElements()) {
            var entry = entries.nextElement();
            String name = com.retromod.util.ZipSecurity.safeEntryName(entry.getName());
            String canonicalName = com.retromod.util.ZipSecurity.canonicalEntryName(name);
            // A merged fat jar repeats folder entries, which carry no content.
            if (!com.retromod.util.ZipSecurity.firstSighting(entryNames, canonicalName, entry.isDirectory(),
                    () -> "duplicate mod JAR entry: " + name)) {
                continue;
            }
            if (entry.isDirectory() || !isRefmapEntry(name)) continue;
            if (++files > MAX_REFMAP_FILES) {
                throw new IOException("mod JAR contains more than " + MAX_REFMAP_FILES
                        + " refmap resources");
            }
            byte[] data;
            try (var input = jar.getInputStream(entry)) {
                data = com.retromod.util.ZipSecurity.safeReadAllBytes(input);
            }
            totalBytes += data.length;
            if (totalBytes > MAX_REFMAP_SCAN_BYTES) {
                throw new IOException("mod JAR refmaps exceed " + MAX_REFMAP_SCAN_BYTES
                        + " expanded bytes");
            }
            RemappedRefmap remapped = remapRefmap(data, mixins, forgeRefmaps, official);
            if (resources.putIfAbsent(name, remapped.bytes()) != null) {
                throw new IOException("duplicate refmap entry: " + name);
            }
            repairs = repairs.merge(remapped.repairs());
        }
        return new ArchiveRefmapPlan(repairs, resources);
    }

    private static ArchiveRefmapPlan prepareRefmapPlan(
            byte[] jarData,
            com.retromod.mixin.MixinCompatibilityTransformer mixins,
            boolean forgeRefmaps, boolean official,
            RetromodTransformer.NestedArchiveBudget budget,
            String archiveKey) throws IOException {
        var repairs = com.retromod.mixin.MixinRefmapRepairIndex.empty();
        Map<String, byte[]> resources = new LinkedHashMap<>();
        Set<String> entryNames = new HashSet<>();
        long totalBytes = 0;
        int files = 0;
        try (var input = new java.util.zip.ZipInputStream(
                new java.io.ByteArrayInputStream(jarData))) {
            java.util.zip.ZipEntry entry;
            while ((entry = input.getNextEntry()) != null) {
                String name = com.retromod.util.ZipSecurity.safeEntryName(entry.getName());
                String canonicalName = com.retromod.util.ZipSecurity.canonicalEntryName(name);
                // A repeated folder entry carries no content, so it is skipped.
                if (!com.retromod.util.ZipSecurity.firstSighting(entryNames, canonicalName, entry.isDirectory(),
                        () -> "duplicate nested JAR entry: " + name)) {
                    continue;
                }
                if (entry.isDirectory() || !isRefmapEntry(name)) continue;
                if (++files > MAX_REFMAP_FILES) {
                    throw new IOException("nested JAR contains more than " + MAX_REFMAP_FILES
                            + " refmap resources");
                }
                String qualifiedName = archiveKey + "!/" + name;
                long allowance = budget.beginRead(
                        com.retromod.util.ZipSecurity.DEFAULT_MAX_ENTRY_SIZE, qualifiedName);
                byte[] data = com.retromod.util.ZipSecurity.safeReadAllBytes(input, allowance);
                budget.completeRead(allowance, data.length);
                totalBytes += data.length;
                if (totalBytes > MAX_REFMAP_SCAN_BYTES) {
                    throw new IOException("nested JAR refmaps exceed " + MAX_REFMAP_SCAN_BYTES
                            + " expanded bytes");
                }
                RemappedRefmap remapped = remapRefmap(data, mixins, forgeRefmaps, official);
                if (resources.putIfAbsent(name, remapped.bytes()) != null) {
                    throw new IOException("duplicate nested refmap entry: " + name);
                }
                repairs = repairs.merge(remapped.repairs());
            }
        }
        return new ArchiveRefmapPlan(repairs, resources);
    }

    private static RemappedRefmap remapRefmap(byte[] data,
            com.retromod.mixin.MixinCompatibilityTransformer mixins,
            boolean forgeRefmaps, boolean official) throws IOException {
        JsonSecurity.validate(data, JsonSecurity.DEFAULT_MAX_BYTES,
                JsonSecurity.DEFAULT_MAX_DEPTH, "Mixin refmap JSON");
        String json = new String(data, java.nio.charset.StandardCharsets.UTF_8);
        var repairs = com.retromod.mixin.MixinRefmapRepairIndex.empty();
        if (forgeRefmaps) {
            com.retromod.core.MixinRefmapRemapper.RemapResult forge =
                    com.retromod.core.MixinRefmapRemapper
                            .remapForgeSelectorsWithRepairs(json, mixins);
            json = forge.json();
            repairs = repairs.merge(forge.repairs());
        }
        if (official) {
            com.retromod.core.MixinRefmapRemapper.RemapResult mapped =
                    com.retromod.core.MixinRefmapRemapper.remapWithRepairs(
                            json,
                            com.retromod.mapping.IntermediaryToMojangMapper.getInstance(),
                            mixins);
            json = mapped.json();
            repairs = repairs.merge(mapped.repairs());
        }
        return new RemappedRefmap(
                json.getBytes(java.nio.charset.StandardCharsets.UTF_8), repairs);
    }

    /** Max Jar-in-Jar nesting depth Retromod recurses through (libraries inside libraries). */
    private static final int MAX_JIJ_DEPTH = 4;
    private static final int MAX_ARCHIVE_ENTRY_COUNT = 100_000;
    private static final long MAX_NESTED_OUTPUT_BYTES =
            com.retromod.util.ZipSecurity.DEFAULT_MAX_ENTRY_SIZE;

    /**
     * Recursively transform a nested Jar-in-Jar library: rewrite its bytecode, relax its metadata,
     * make its mixin configs non-fatal, and recurse into its own bundled jars up to
     * {@link #MAX_JIJ_DEPTH}. A mod registering content through a JiJ'd library references
     * relocated/intermediary names there too (#71). Mirrors FabricModTransformer.remapNestedJar.
     */
    /** Applies post-remap repairs to a nested library's prepared Mixin. */
    private static byte[] repairNestedMixin(
            com.retromod.mixin.MixinCompatibilityTransformer mixins, byte[] classBytes,
            String className, com.retromod.mixin.MixinRefmapRepairIndex refmapRepairs) {
        try {
            return mixins.applyPostRemapRepairs(classBytes, refmapRepairs);
        } catch (Throwable t) {
            // The remapped bytecode is still worth keeping.
            return classBytes;
        }
    }

    // Package-private for NestedJarRecursionTest.
    static byte[] transformNestedJar(byte[] jarData, int depth) throws IOException {
        return transformNestedJar(jarData, depth, false);
    }

    // Package-private for loader-specific nested resource tests.
    static byte[] transformNestedJar(byte[] jarData, int depth, boolean forgeRefmaps)
            throws IOException {
        return transformNestedJar(jarData, depth, forgeRefmaps,
                RetromodTransformer.NestedArchiveBudget.defaults());
    }

    static byte[] transformNestedJar(byte[] jarData, int depth, boolean forgeRefmaps,
            RetromodTransformer.NestedArchiveBudget budget) throws IOException {
        return transformNestedJar(jarData, depth, forgeRefmaps,
                budget, "nested-depth-" + depth + ".jar");
    }

    private static byte[] transformNestedJar(byte[] jarData, int depth, boolean forgeRefmaps,
            RetromodTransformer.NestedArchiveBudget budget,
            String syntheticKey) throws IOException {
        return transformNestedJarChecked(
                jarData, depth, forgeRefmaps, budget, syntheticKey);
    }

    private static byte[] transformNestedJarChecked(byte[] jarData, int depth,
            boolean forgeRefmaps,
            RetromodTransformer.NestedArchiveBudget budget,
            String syntheticKey) throws IOException {
        Objects.requireNonNull(jarData, "jarData");
        Objects.requireNonNull(budget, "budget");
        Objects.requireNonNull(syntheticKey, "syntheticKey");

        // A bundled jar that lists an entry twice keeps one copy of each, so every step below can read it.
        jarData = com.retromod.core.NestedJarEntries.withSingleEntries(jarData, syntheticKey);
        budget.reserve(0, syntheticKey);
        if (com.retromod.core.NestedArchivePolicy.shouldPreserve(
                jarData, budget, syntheticKey)) {
            return jarData;
        }

        // A bundled jar is checked against the library mods its own metadata requires, not the outer mod's.
        try (var requirements = RetromodTransformer.getInstance().requireLibrariesOfNestedJar(jarData)) {
            var bais = new java.io.ByteArrayInputStream(jarData);
            var boundedOutput = new BoundedNestedOutput(
                    MAX_NESTED_OUTPUT_BYTES, jarData.length);
            boolean modified = false;
            RetromodTransformer transformer = RetromodTransformer.getInstance();
            Map<String, byte[]> classBytes =
                    RetromodTransformer.readJarClassBytes(jarData, budget);
            // Handlers another class of this library calls or references, which the subscriber guard keeps.
            Set<String> handlerReferences = com.retromod.shim.forge.NeoForgeAutoSubscriberGuard
                    .methodsReferencedAcrossClasses(classBytes.values());
            Set<String> entryNames = new HashSet<>();
            // Built here rather than reused, because it snapshots the redirects registered so far.
            var nestedMixins = new com.retromod.mixin.MixinCompatibilityTransformer(
                    transformer);
            boolean official = com.retromod.core.RetromodVersion
                    .isUnobfuscatedTarget(TARGET_MC_VERSION);
            ArchiveRefmapPlan refmapPlan = prepareRefmapPlan(
                    jarData, nestedMixins, forgeRefmaps, official, budget, syntheticKey);

            // The bundled jar gets its own rename decision, and its hierarchy is served renamed.
            var typeRenames = com.retromod.core.LegacyJarTypeRenames.forJar(
                    transformer, classBytes.values());
            // A bundled mod loads its own @Mod class and data, so it gets its own biome modifier.
            var biomeWiring = com.retromod.shim.forge.LegacyBiomeLoadingBridge
                    .forJar(transformer, classBytes.values());
            // And its own constructor calls, decided from its own classes.
            var constructorHooks = com.retromod.shim.forge.ModConstructorHooks
                    .forJar(transformer, classBytes.values());
            // Plain resources are held back and migrated after the loop, with the classes as
            // written, like the outer jar's.
            var resources = new com.retromod.resources.MapResourceTree();
            Map<String, byte[]> writtenClasses = new java.util.LinkedHashMap<>();
            Map<String, byte[]> heldRefmaps = new java.util.LinkedHashMap<>();
            Set<String> streamedNames = new HashSet<>();
            var nestedWideners = com.retromod.core.AccessWidenerRemapper.declaredWidenersInJar(jarData);
            var nestedMixinConfigs = com.retromod.core.TomlMixinConfigs.fromJarBytes(jarData);
            Set<String> nestedEntryNames = com.retromod.core.TomlMixinConfigs.entryNames(jarData);
            try (var hierarchyScope = transformer.pushJarClassBytesProvider(
                         typeRenames.over(classBytes::get));
                 // A block filled into a static field of one class can be registered by another.
                 var registryIdScope = transformer.pushJarRegistryIds(
                         transformer.indexJarRegistryIds(classBytes.values()));
                 var openedFinals = transformer.pushJarOpenedFinals(
                         com.retromod.shim.common.OpenedFinalMethods.read(jarData, TARGET_MC_VERSION));
                 var jis = new java.util.zip.ZipInputStream(bais);
                 var jos = new java.util.jar.JarOutputStream(boundedOutput)) {

                java.util.zip.ZipEntry entry;
                while ((entry = jis.getNextEntry()) != null) {
                    String name = com.retromod.util.ZipSecurity.safeEntryName(entry.getName());
                    String canonicalName =
                            com.retromod.util.ZipSecurity.canonicalEntryName(name);
                    // A repeated folder entry carries no content, so it is skipped.
                    if (!com.retromod.util.ZipSecurity.firstSighting(entryNames, canonicalName, entry.isDirectory(),
                            () -> "duplicate nested JAR entry: " + name)) {
                        continue;
                    }
                    // A bundled library is its own module, so it cannot keep Mixin's synthetic package either.
                    if (com.retromod.core.ForgeModTransformer.dropsMixinSyntheticEntry(name, TARGET_MC_VERSION)) {
                        modified = true;
                        continue;
                    }

                    if (entry.isDirectory()) {
                        budget.reserve(0, syntheticKey + "!/" + name);
                        jos.putNextEntry(new java.util.jar.JarEntry(name));
                        jos.closeEntry();
                        continue;
                    }

                    String qualifiedName = syntheticKey + "!/" + name;
                    long allowance = budget.beginRead(
                            com.retromod.util.ZipSecurity.DEFAULT_MAX_ENTRY_SIZE, qualifiedName);
                    byte[] data = com.retromod.util.ZipSecurity.safeReadAllBytes(jis, allowance);
                    budget.completeRead(allowance, data.length);

                    // Held back until every class is written, so an entry can follow its repaired handler.
                    if (isRefmapEntry(name)) {
                        heldRefmaps.put(name, data);
                        continue;
                    }
                    // Held back for the resource migration after the loop.
                    if (com.retromod.resources.ModResourceMigrations.isMigratedResource(name)
                            && !nestedWideners.contains(name)) {
                        resources.write(name, data);
                        continue;
                    }

                    if (name.endsWith(".class")) {
                            String className = name.substring(0, name.length() - ".class".length());
                            try {
                                // A rename alone still changes the jar.
                                byte[] renamed = typeRenames.apply(data);
                                if (renamed != data) {
                                    data = renamed;
                                    modified = true;
                                }
                                byte[] preparedMixin = nestedMixins.transformMixinClass(data);
                                if (preparedMixin != data) {
                                    data = preparedMixin;
                                    modified = true;
                                }
                                byte[] t = transformer.transformClass(data, className);
                                if (t != null && t != data) { data = t; modified = true; }
                            } catch (Exception failure) {
                                // Written untranslated, so the warning names it and its library for a later crash.
                                LOGGER.warn("Could not translate {} in bundled library {} ({}). It is written "
                                        + "untranslated and may fail when the library loads.",
                                        className, syntheticKey, failure.toString());
                            }
                            // A bundled library ships its own mixins, and they need the same
                            // repairs as the mod's or they cannot resolve their targets.
                            byte[] repaired = repairNestedMixin(
                                    nestedMixins, data, className, refmapPlan.repairs());
                            if (repaired != data) { data = repaired; modified = true; }
                            if (constructorHooks != null) {
                                byte[] hooked = constructorHooks.apply(data);
                                if (hooked != data) { data = hooked; modified = true; }
                            }
                            // A bundled library's subscribers load on the host like the mod's, so they get the same guard.
                            byte[] guarded = com.retromod.shim.forge.NeoForgeAutoSubscriberGuard.apply(data, event -> false, handlerReferences::contains);
                            if (guarded != data) { data = guarded; modified = true; }
                            // Wired last, so the registration call lands in the finished constructor.
                            if (biomeWiring != null) {
                                byte[] wired = biomeWiring.wireClass(data);
                                if (wired != data) { data = wired; modified = true; }
                            }
                            writtenClasses.put(name, data);
                        } else if (name.endsWith(".mixins.json") || name.endsWith("mixin.json")
                                || (name.contains("mixin") && name.endsWith(".json"))) {
                            byte[] patched = makeMixinConfigNonFatal(data);
                            if (patched != data) modified = true;
                            data = patched;
                        } else if (com.retromod.core.AccessWidenerRemapper.isWidener(name, nestedWideners)
                                   && com.retromod.core.RetromodVersion.isUnobfuscatedTarget(TARGET_MC_VERSION)) {
                            // Nested-jar access widener (e.g. cloth-config bundled inside a mod): an
                            // intermediary AW crashes Fabric's classTweaker reader on a 26.1+ host.
                            // Remap it to official (parity with the runtime nested-jar path).
                            String remapped = com.retromod.core.AccessWidenerRemapper.remapToOfficial(
                                    new String(data, java.nio.charset.StandardCharsets.UTF_8),
                                    com.retromod.mapping.IntermediaryToMojangMapper.getInstance());
                            byte[] t = remapped.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                            if (!java.util.Arrays.equals(t, data)) { data = t; modified = true; }
                        } else if (name.equals("META-INF/accesstransformer.cfg")) {
                            byte[] t = com.retromod.core.ForgeModTransformer
                                    .prepareAccessTransformer(new String(
                                            data, java.nio.charset.StandardCharsets.UTF_8), TARGET_MC_VERSION)
                                    .getBytes(java.nio.charset.StandardCharsets.UTF_8);
                            if (!java.util.Arrays.equals(t, data)) { data = t; modified = true; }
                        } else if (name.equals("fabric.mod.json")) {
                            data = relaxFabricModDependencies(data);
                            modified = true;
                        } else if (name.equals("quilt.mod.json")) {
                            data = QuiltMetadataCompat.updateMinecraftVersion(
                                    data, TARGET_MC_VERSION);
                            modified = true;
                        } else if (name.equals("META-INF/mods.toml") || name.equals("META-INF/neoforge.mods.toml")) {
                            data = relaxNeoForgeDependencies(data);
                            if (name.equals("META-INF/neoforge.mods.toml")) {
                                data = com.retromod.core.TomlMixinConfigs.withConfigs(data, nestedMixinConfigs,
                                        nestedEntryNames::contains, TARGET_MC_VERSION, false,
                                        transformer.getModSourceVersion());
                            }
                            modified = true;
                        } else if (depth < MAX_JIJ_DEPTH
                                && (name.startsWith("META-INF/jars/") || name.startsWith("META-INF/jarjar/"))
                                && name.endsWith(".jar")) {
                            byte[] t = transformNestedJarChecked(data, depth + 1, forgeRefmaps,
                                    budget, syntheticKey + "!/" + name);
                            if (t != data) { data = t; modified = true; }
                        }

                    if (data.length > com.retromod.util.ZipSecurity.DEFAULT_MAX_ENTRY_SIZE) {
                        throw new IOException("rewritten nested JAR entry exceeds "
                                + com.retromod.util.ZipSecurity.DEFAULT_MAX_ENTRY_SIZE
                                + " bytes: " + name);
                    }
                    jos.putNextEntry(new java.util.jar.JarEntry(name));
                    jos.write(data);
                    jos.closeEntry();
                    // Remember the name, so a migrated file cannot duplicate it.
                    streamedNames.add(canonicalName);
                }

                for (var refmap : heldRefmaps.entrySet()) {
                    byte[] planned = refmapPlan.resources().getOrDefault(refmap.getKey(), refmap.getValue());
                    byte[] written = retargetRefmap(planned, writtenClasses, transformer);
                    if (!java.util.Arrays.equals(written, refmap.getValue())) modified = true;
                    if (written.length > com.retromod.util.ZipSecurity.DEFAULT_MAX_ENTRY_SIZE) {
                        throw new IOException("rewritten nested JAR entry exceeds "
                                + com.retromod.util.ZipSecurity.DEFAULT_MAX_ENTRY_SIZE
                                + " bytes: " + refmap.getKey());
                    }
                    jos.putNextEntry(new java.util.jar.JarEntry(refmap.getKey()));
                    jos.write(written);
                    jos.closeEntry();
                    streamedNames.add(com.retromod.util.ZipSecurity.canonicalEntryName(refmap.getKey()));
                }

                // The biome modifier entry is data, so it goes through the migration with the rest.
                if (biomeWiring != null) {
                    for (var biomeEntry : biomeWiring.dataEntries().entrySet()) {
                        resources.write(biomeEntry.getKey(), biomeEntry.getValue());
                        modified = true;
                    }
                }
                // A renamed or added file changes the jar even when no class did. The source is
                // read from the original bytes, since the loop relaxed the minecraft dependency.
                if (com.retromod.resources.ModResourceMigrations.standard().run(resources,
                        nestedResourceContext(jarData, writtenClasses, forgeRefmaps, transformer)) > 0) {
                    modified = true;
                }
                // Write the migrated files under the same size cap. One that matches a streamed
                // entry is a duplicate.
                for (var resource : resources.entries().entrySet()) {
                    if (resource.getValue().length > com.retromod.util.ZipSecurity.DEFAULT_MAX_ENTRY_SIZE) {
                        throw new IOException("rewritten nested JAR entry exceeds "
                                + com.retromod.util.ZipSecurity.DEFAULT_MAX_ENTRY_SIZE
                                + " bytes: " + resource.getKey());
                    }
                    if (!streamedNames.add(resource.getKey())) {
                        throw new IOException("duplicate nested JAR entry: " + resource.getKey());
                    }
                    jos.putNextEntry(new java.util.jar.JarEntry(resource.getKey()));
                    jos.write(resource.getValue());
                    jos.closeEntry();
                }
            }

            byte[] transformed = modified ? boundedOutput.toByteArray() : jarData;
            // An old mixin hook on a method the host moved goes into a new mixin of the library's own.
            byte[] relocated = com.retromod.mixin.MixinRelocations.applyToJarBytes(transformed, transformer);
            if (relocated != transformed) {
                transformed = relocated;
                modified = true;
            }
            // As for the outer mod, a reference the host still lacks goes to a rebuilt old-shape member.
            byte[] relinked = com.retromod.core.OldShapeRelink.applyToJarBytes(transformed, transformer,
                    forgeRefmaps ? "forge" : "fabric", TARGET_MC_VERSION);
            if (relinked != transformed) {
                transformed = relinked;
                modified = true;
            }
            // A bundled Fabric mod is its own mod, so its own widener opens the types the host sealed.
            byte[] unsealed = com.retromod.core.SealedSupertypeUnsealer.applyToJarBytes(transformed, TARGET_MC_VERSION,
                    com.retromod.core.SealedSupertypeUnsealer.offlineHost(transformer.getFuzzyResolver()));
            if (unsealed != transformed) {
                transformed = unsealed;
                modified = true;
            }
            var embedding = com.retromod.core.SyntheticEmbedder.embedIntoJarBytes(
                    transformed, syntheticKey, transformer);
            if (!embedding.succeeded()) {
                return jarData;
            }
            if (embedding.jarBytes().length > MAX_NESTED_OUTPUT_BYTES) {
                throw new IOException("rewritten nested JAR exceeds "
                        + MAX_NESTED_OUTPUT_BYTES + " bytes after helper relocation");
            }
            boolean changed = modified || embedding.embeddedCount() > 0;
            return changed
                    ? JarSignatureSanitizer.sanitizeJarBytes(
                            embedding.jarBytes(), MAX_NESTED_OUTPUT_BYTES)
                    : embedding.jarBytes();
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("could not rewrite nested JAR", e);
        }
    }

    /** The resource migration context for a nested jar on the offline paths. */
    static com.retromod.resources.MigrationContext nestedResourceContext(byte[] originalJar,
            Map<String, byte[]> writtenClasses, boolean forgeFamilyHost,
            RetromodTransformer transformer) {
        // A bundled jar is a mod of its own, built for whatever its own metadata says, so the
        // source comes from its original bytes.
        var source = com.retromod.resources.SourceVersionResolver.inspect(originalJar);
        return com.retromod.resources.MigrationContext.builder(TARGET_MC_VERSION)
                .source(source)
                .targetLoader(com.retromod.resources.MigrationContext.Loader
                        .forNestedTransform(forgeFamilyHost, source.loader()))
                .equipmentAssets(com.retromod.shim.common.LegacyEquipmentBridge.isRegistered(transformer))
                // Classes are passed by entry name, since the nested tree holds only resources.
                .classes(writtenClasses.keySet(), writtenClasses::get)
                .nested(true)
                .build();
    }

    static final class BoundedNestedOutput extends OutputStream {
        private static final int MAX_INITIAL_CAPACITY = 1024 * 1024;

        private final ByteArrayOutputStream output;
        private final long maxBytes;
        private long written;

        BoundedNestedOutput(long maxBytes, int expectedBytes) {
            if (maxBytes < 0) {
                throw new IllegalArgumentException("nested output limit cannot be negative");
            }
            this.maxBytes = maxBytes;
            int initialCapacity = Math.max(32,
                    Math.min(Math.max(expectedBytes, 0), MAX_INITIAL_CAPACITY));
            this.output = new ByteArrayOutputStream(initialCapacity);
        }

        @Override
        public void write(int value) throws IOException {
            reserve(1);
            output.write(value);
        }

        @Override
        public void write(byte[] bytes, int offset, int length) throws IOException {
            Objects.checkFromIndexSize(offset, length, bytes.length);
            reserve(length);
            output.write(bytes, offset, length);
        }

        byte[] toByteArray() {
            return output.toByteArray();
        }

        long size() {
            return written;
        }

        private void reserve(long bytes) throws IOException {
            if (bytes > maxBytes - written) {
                throw new IOException("rewritten nested JAR exceeds " + maxBytes + " bytes");
            }
            written += bytes;
        }
    }

    /** The wideners the jar's fabric.mod.json declares, or none when it has no readable one. */
    private static java.util.Set<String> declaredWideners(java.util.jar.JarFile jar) {
        var metadata = jar.getEntry("fabric.mod.json");
        if (metadata == null) return java.util.Set.of();
        try (var input = jar.getInputStream(metadata)) {
            return com.retromod.core.AccessWidenerRemapper.declaredWideners(
                    com.retromod.util.ZipSecurity.safeReadAllBytes(input, 2L * 1024 * 1024));
        } catch (IOException e) {
            return java.util.Set.of();
        }
    }

    /** The toml with the shared offline relaxation, or the original bytes when it fails. */
    private static byte[] relaxNeoForgeDependencies(byte[] tomlData) {
        try {
            return com.retromod.core.ForgeModTransformer.relaxDependencies(
                    new String(tomlData, java.nio.charset.StandardCharsets.UTF_8))
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) {
            return tomlData;
        }
    }

    /**
     * Patch mod metadata (version constraints) in-place: rewrite fabric.mod.json, quilt.mod.json,
     * mods.toml, neoforge.mods.toml to relax version ranges for 26.1+.
     */
    static void patchModMetadata(Path jarPath) throws Exception {
        // With no loader named, the data is migrated for the host's loader.
        patchModMetadata(jarPath, com.retromod.resources.MigrationContext.Loader.host());
    }

    /** The same rewrite, migrating the data for {@code targetLoader} as the full transform does. */
    static void patchModMetadata(Path jarPath,
            com.retromod.resources.MigrationContext.Loader targetLoader) throws Exception {
        patchModMetadata(jarPath,
                com.retromod.util.ZipSecurity.DEFAULT_MAX_ENTRY_SIZE,
                com.retromod.util.ArchiveLimits.maxTotalBytes(),
                MAX_ARCHIVE_ENTRY_COUNT, targetLoader);
    }

    /** Whether the metadata patch rewrites this entry, so it has to be read into memory. */
    private static boolean rewritesInMetadataPatch(String entryName) {
        return entryName.equals("fabric.mod.json") || entryName.equals("quilt.mod.json")
                || entryName.equals("META-INF/mods.toml") || entryName.equals("META-INF/neoforge.mods.toml")
                || entryName.equals("META-INF/accesstransformer.cfg")
                || com.retromod.resources.ModDataMigrator.isMigratableData(entryName);
    }

    /** Testable bounded entry point for the in-place metadata rewrite. */
    static void patchModMetadata(Path jarPath, long maxEntryBytes,
            long maxExpandedBytes, int maxEntries) throws Exception {
        patchModMetadata(jarPath, maxEntryBytes, maxExpandedBytes, maxEntries,
                com.retromod.resources.MigrationContext.Loader.host());
    }

    private static void patchModMetadata(Path jarPath, long maxEntryBytes,
            long maxExpandedBytes, int maxEntries,
            com.retromod.resources.MigrationContext.Loader targetLoader) throws Exception {
        if (maxEntryBytes <= 0 || maxExpandedBytes <= 0 || maxEntries <= 0) {
            throw new IllegalArgumentException("metadata patch limits must be positive");
        }

        Path absoluteJar = com.retromod.util.ZipSecurity.requireRegularFileNoFollow(
                jarPath, "metadata patch input");
        Path parent = absoluteJar.getParent();
        if (parent == null) {
            throw new IOException("Mod JAR has no parent directory: " + jarPath);
        }
        Path tempJar = Files.createTempFile(parent,
                "." + absoluteJar.getFileName() + ".", ".tmp");

        try {
            try (var inJar = new java.util.jar.JarFile(absoluteJar.toFile());
                 var outJar = new java.util.jar.JarOutputStream(
                         Files.newOutputStream(tempJar))) {

                if (inJar.size() > maxEntries) {
                    throw new IOException("Mod JAR contains more than " + maxEntries
                            + " entries: " + absoluteJar.getFileName());
                }

                var entries = inJar.entries();
                Set<String> canonicalNames = new HashSet<>();
                long expandedInputBytes = 0;
                long expandedOutputBytes = 0;
                int entryCount = 0;
                while (entries.hasMoreElements()) {
                    var entry = entries.nextElement();
                    if (++entryCount > maxEntries) {
                        throw new IOException("Mod JAR contains more than " + maxEntries
                                + " entries: " + absoluteJar.getFileName());
                    }
                    String entryName = com.retromod.util.ZipSecurity.safeEntryName(
                            entry.getName());
                    String canonicalName = com.retromod.util.ZipSecurity.canonicalEntryName(
                            entryName);
                    // A merged fat jar repeats folder entries, which carry no content.
                    if (!com.retromod.util.ZipSecurity.firstSighting(canonicalNames, canonicalName,
                            entry.isDirectory(), () -> "Mod JAR contains a duplicate normalized entry: " + entryName)) {
                        continue;
                    }

                    outJar.putNextEntry(new java.util.jar.JarEntry(
                            com.retromod.resources.ModDataMigrator.migratedEntryName(entryName, TARGET_MC_VERSION)));

                    if (!entry.isDirectory() && entry.getSize() > maxEntryBytes
                            && !rewritesInMetadataPatch(entryName)) {
                        // Too large to hold in memory, and copied as it is.
                        long copied;
                        try (var is = inJar.getInputStream(entry)) {
                            copied = com.retromod.util.ZipSecurity.copyBounded(is, outJar,
                                    Math.max(0, maxExpandedBytes - expandedInputBytes), entryName);
                        }
                        expandedInputBytes = reserveMetadataPatchBytes(expandedInputBytes, copied,
                                maxExpandedBytes, entryName, "input");
                        expandedOutputBytes = reserveMetadataPatchBytes(expandedOutputBytes, copied,
                                maxExpandedBytes, entryName, "output");
                    } else if (!entry.isDirectory()) {
                        try (var is = inJar.getInputStream(entry)) {
                            long remainingInput = maxExpandedBytes - expandedInputBytes;
                            if (remainingInput <= 0) {
                                if (is.read() != -1) {
                                    throw new IOException("Mod JAR exceeds the metadata patch "
                                            + "expanded-byte limit at " + entryName);
                                }
                            }
                            byte[] data = remainingInput <= 0
                                    ? new byte[0]
                                    : com.retromod.util.ZipSecurity.safeReadAllBytes(
                                            is, Math.min(maxEntryBytes, remainingInput));
                            expandedInputBytes = reserveMetadataPatchBytes(
                                    expandedInputBytes, data.length, maxExpandedBytes,
                                    entryName, "input");

                            if (entryName.equals("fabric.mod.json")) {
                                data = relaxFabricModDependencies(data);
                            } else if (entryName.equals("quilt.mod.json")) {
                                data = QuiltMetadataCompat.updateMinecraftVersion(
                                        data, TARGET_MC_VERSION);
                            } else if (entryName.equals("META-INF/mods.toml") ||
                                       entryName.equals("META-INF/neoforge.mods.toml")) {
                                data = relaxNeoForgeDependencies(data);
                            } else if (entryName.equals("META-INF/accesstransformer.cfg")) {
                                data = com.retromod.core.ForgeModTransformer.normalizeAccessTransformer(
                                        new String(data, java.nio.charset.StandardCharsets.UTF_8))
                                        .getBytes(java.nio.charset.StandardCharsets.UTF_8);
                            } else if (com.retromod.resources.ModDataMigrator.isMigratableData(entryName)) {
                                // A mod that is compatible by version takes this metadata-only branch,
                                // yet its data can still use an old format. migrate() runs each
                                // rewrite only from the release that changed it.
                                data = com.retromod.resources.ModDataMigrator.migrate(
                                        entryName, data, TARGET_MC_VERSION, targetLoader);
                            }

                            if (data.length > maxEntryBytes) {
                                throw new IOException("Metadata patch output entry exceeds "
                                        + maxEntryBytes + " bytes: " + entryName);
                            }
                            expandedOutputBytes = reserveMetadataPatchBytes(
                                    expandedOutputBytes, data.length, maxExpandedBytes,
                                    entryName, "output");
                            outJar.write(data);
                        }
                    }

                    outJar.closeEntry();
                }
            }

            JarSignatureSanitizer.sanitizeJar(
                    tempJar, maxEntryBytes, maxExpandedBytes, maxEntries);
            try (var ignored = new java.util.jar.JarFile(tempJar.toFile())) {
                // Validate the staged central directory before replacing the original.
            }
            moveReplacing(tempJar, absoluteJar);
        } finally {
            Files.deleteIfExists(tempJar);
        }
    }

    private static long reserveMetadataPatchBytes(long used, long added, long maximum,
            String entryName, String direction) throws IOException {
        if (added < 0 || used < 0 || added > maximum - used) {
            throw new IOException("Mod JAR metadata patch " + direction
                    + " exceeds " + maximum + " expanded bytes at " + entryName);
        }
        return used + added;
    }

    private static boolean shouldTransformClass(String entryName, ModVersionInfo info) {
        String pkg = entryName.substring(0, Math.max(0, entryName.lastIndexOf('/') + 1));
        return info.modPackages().contains(pkg);
    }
    
    /** Transform a legacy mod for the current target version. */
    private static void legacyCommand(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("Usage: legacy <mod.jar> [--output <output.jar>]");
            System.exit(1);
        }
        
        Path modPath = Path.of(args[1]);
        Path outputPath = null;
        
        for (int i = 2; i < args.length; i++) {
            if ("--output".equals(args[i]) && i + 1 < args.length) {
                outputPath = Path.of(args[++i]);
            }
        }
        
        System.out.println("Retromod legacy transform");
        System.out.println("Target: Minecraft " + TARGET_MC_VERSION);
        System.out.println();

        LegacyModSupport legacySupport = new LegacyModSupport(
            modPath.getParent(), TARGET_MC_VERSION
        );

        System.out.println("Analyzing mod: " + modPath.getFileName());
        LegacyModAnalysis analysis = legacySupport.analyzeMod(modPath);
        
        System.out.println();
        System.out.println("Analysis");
        System.out.println("Loader: " + analysis.modLoader);
        System.out.println("Built for Minecraft: " + analysis.targetMcVersion);
        System.out.println("Source era: " + analysis.sourceEpoch.name);
        System.out.println("Java version: " + analysis.sourceJavaVersion);
        System.out.println("Class file version: " + analysis.classFileVersion);
        System.out.println("Complexity: " + analysis.complexity);
        System.out.println("Virtual loader: " + (analysis.needsVirtualLoader ? "required" : "not needed"));
        System.out.println("Version steps: " + analysis.epochTransitions.size());
        System.out.println();
        
        if (analysis.epochTransitions.isEmpty()) {
            System.out.println("This mod does not need any version changes.");
            return;
        }
        
        System.out.println("Changes");
        for (EpochTransition t : analysis.epochTransitions) {
            System.out.println("  -> " + t.name());
        }
        System.out.println();

        Path result = legacySupport.transformMod(modPath, analysis);
        
        if (outputPath != null && !result.equals(outputPath)) {
            Path parent = outputPath.toAbsolutePath().normalize().getParent();
            if (parent != null) Files.createDirectories(parent);
            ArchivePublication.moveReplacing(result, outputPath);
            result = outputPath;
        }
        
        System.out.println();
        System.out.println("Updated mod");
        System.out.println("Output: " + result);
        System.out.println("Test the result in game and review any warnings above.");
    }
    
    /**
     * Generate Fabric dependency overrides to bypass version checks. Fabric blocks mods
     * before Retromod can transform them.
     */
    private static void overridesCommand(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("Usage: retromod overrides <minecraft-dir> [target-version]");
            System.err.println("  minecraft-dir: Path to .minecraft folder");
            System.err.println("  target-version: Target MC version (default: " + TARGET_MC_VERSION + ")");
            return;
        }
        
        Path minecraftDir = Paths.get(args[1]);
        String targetVersion = args.length > 2 ? args[2] : TARGET_MC_VERSION;
        
        if (!Files.isDirectory(minecraftDir)) {
            System.err.println("This is not a directory: " + minecraftDir);
            return;
        }
        
        Path modsDir = minecraftDir.resolve("mods");
        Path configDir = minecraftDir.resolve("config");
        
        if (!Files.isDirectory(modsDir)) {
            System.err.println("No mods folder was found in " + minecraftDir);
            return;
        }
        
        Files.createDirectories(configDir);
        
        System.out.println("Retromod dependency overrides");
        System.out.println("Scanning mods folder: " + modsDir);
        System.out.println("Target Minecraft version: " + targetVersion);
        System.out.println();
        
        Set<String> modIds = new java.util.HashSet<>();

        try (var stream = Files.list(modsDir)) {
            for (Path jar : stream.filter(p -> p.toString().endsWith(".jar")).toList()) {
                try (java.util.jar.JarFile jarFile = new java.util.jar.JarFile(jar.toFile())) {
                    var fabricEntry = jarFile.getEntry("fabric.mod.json");
                    if (fabricEntry != null) {
                        try (var is = jarFile.getInputStream(fabricEntry)) {
                            String json = new String(
                                com.retromod.util.ZipSecurity.safeReadAllBytes(is),
                                java.nio.charset.StandardCharsets.UTF_8);
                            // pull the mod ID out by hand
                            int idStart = json.indexOf("\"id\"");
                            if (idStart > 0) {
                                int colonPos = json.indexOf(":", idStart);
                                int quoteStart = json.indexOf("\"", colonPos + 1);
                                int quoteEnd = json.indexOf("\"", quoteStart + 1);
                                if (quoteStart > 0 && quoteEnd > quoteStart) {
                                    String modId = json.substring(quoteStart + 1, quoteEnd);
                                    modIds.add(modId);
                                    System.out.println("  Found mod: " + modId + " (" + jar.getFileName() + ")");
                                }
                            }
                        }
                    }
                } catch (Exception e) {
                    System.err.println("  Warning: Could not read " + jar.getFileName() + ": " + e.getMessage());
                }
            }
        }
        
        if (modIds.isEmpty()) {
            System.out.println("No Fabric mods found that need overrides.");
            return;
        }
        
        Path overridesFile = configDir.resolve("fabric_loader_dependencies.json");
        
        StringBuilder json = new StringBuilder();
        json.append("{\n");
        json.append("  \"version\": 1,\n");
        json.append("  \"overrides\": {\n");
        
        boolean first = true;
        for (String modId : modIds) {
            if (!first) json.append(",\n");
            first = false;
            
            json.append("    \"").append(modId).append("\": {\n");
            json.append("      \"-depends\": {\n");
            json.append("        \"minecraft\": \"*\"\n");
            json.append("      },\n");
            json.append("      \"+depends\": {\n");
            // fabricloader stays the mod's own: its floor sets the Mixin compatibility of its mixins.
            json.append("        \"minecraft\": \">=1.14\"\n");
            json.append("      }\n");
            json.append("    }");
        }
        
        json.append("\n  }\n");
        json.append("}\n");
        
        Files.writeString(overridesFile, json.toString());
        
        System.out.println("Generated dependency overrides for " + modIds.size() + " mods");
        System.out.println("File: " + overridesFile);
        System.out.println();
        System.out.println("These overrides only let Fabric inspect the mods. They do not repair");
        System.out.println("incompatible APIs. Use `retromod prepare` to update the jars too.");
    }
    
    /** Translates the old mods of an instance and installs them in its mods folder. */
    private static void prepareCommand(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("Usage: retromod prepare <minecraft-dir> --target <version> "
                    + "[--target-loader <loader>] [--aot] [--mc-jar <target.jar>] [--verify]");
            System.err.println("  minecraft-dir: the game directory that holds mods/");
            System.err.println("  --target: the game's Minecraft version (or --mc-jar with its client jar)");
            System.err.println("  --target-loader: forge or neoforge, required for Forge and NeoForge mods");
            return;
        }

        Path gameDir = Paths.get(args[1]);
        Path modsDir = gameDir.resolve("mods");
        if (!Files.isDirectory(modsDir)) {
            System.err.println("No mods folder was found in " + gameDir
                    + ". Pass the game directory that holds mods/.");
            return;
        }
        boolean useAot = Arrays.asList(args).contains("--aot");
        boolean verify = Arrays.asList(args).contains("--verify");
        String mcJarArg = optionValue(args, "--mc-jar");
        Path mcJar = mcJarArg == null ? null : Path.of(mcJarArg);
        String loaderArg = optionValue(args, "--target-loader");
        String loader = loaderArg == null ? null : loaderArg.trim().toLowerCase(Locale.ROOT);

        // prepare replaces jars in mods/, so a default target could install unusable jars.
        if (!targetMcVersionExplicit && (mcJar == null || inferMinecraftVersion(mcJar) == null)) {
            System.err.println("prepare changes " + modsDir + ", so it needs the game's Minecraft "
                    + "version. Add --target <version>, or --mc-jar with that version's client jar. "
                    + "Nothing was changed.");
            return;
        }
        configureTargetFromMinecraftJar(mcJar);

        System.out.println("Preparing this Minecraft instance");
        System.out.println("Minecraft directory: " + gameDir);
        System.out.println("Target: Minecraft " + TARGET_MC_VERSION + ", loader "
                + (loader == null ? "not given" : loader));
        System.out.println("Mode: " + (useAot ? "ahead-of-time" : "transform"));
        System.out.println();

        // Staged outside mods/, because Quilt also loads jars in its sub-folders.
        Path staging = Files.createTempDirectory(gameDir, ".retromod-prepare-");
        try {
            List<String> batchArgs = new ArrayList<>(List.of(
                    "batch", modsDir.toString(), "--output", staging.toString()));
            if (useAot) batchArgs.add("--aot");
            if (mcJar != null) batchArgs.addAll(List.of("--mc-jar", mcJar.toString()));
            if (verify) batchArgs.add("--verify");
            BatchResult result = batchCommand(batchArgs.toArray(String[]::new));
            installPrepared(gameDir, modsDir, loader, result);
        } finally {
            deleteStagingFolder(staging);
        }
    }

    /** Installs each translated old mod as {@code <name>-retromod.jar} and reports the rest. */
    private static void installPrepared(Path gameDir, Path modsDir, String loader, BatchResult result)
            throws IOException {
        List<BatchEntry> install = new ArrayList<>();
        List<String> left = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        for (BatchEntry entry : result.entries()) {
            String name = entry.source().getFileName().toString();
            String current = ": built for Minecraft " + TARGET_MC_VERSION + ", or its version is unknown";
            // Retromod's own jar stays whatever the batch did with it, a failure included.
            if (isRetromodJar(entry.source(), entry.info())) {
                left.add(name + ": Retromod or a jar it already translated");
            } else if (entry.status() == BatchStatus.FAILED) {
                if (entry.info() == null || entry.info().needsTransformation(TARGET_MC_VERSION)) {
                    problems.add(name + ": could not be translated (" + entry.detail() + ")");
                } else {
                    // A current mod runs without translation, so its failed API repair blocks nothing.
                    left.add(name + current + ". The batch failed on it (" + entry.detail()
                            + "), so it stays as it was");
                }
            } else if (entry.status() == BatchStatus.SKIPPED) {
                left.add(name + ": " + entry.detail());
            } else if (entry.status() == BatchStatus.UPDATED
                    && entry.info().needsTransformation(TARGET_MC_VERSION)) {
                // Only a mod built for an older Minecraft is replaced. An API repair alone also
                // reports UPDATED, but the jar it came from already runs on this version.
                install.add(entry);
            } else {
                left.add(name + current);
            }
        }

        // Forge and NeoForge read different metadata, so a Forge-family jar needs the loader named.
        List<String> forgeFamily = install.stream().filter(entry -> isForgeFamily(entry.info()))
                .map(entry -> entry.source().getFileName().toString()).toList();
        if (!forgeFamily.isEmpty() && !"forge".equals(loader) && !"neoforge".equals(loader)) {
            System.err.println();
            System.err.println("These Forge or NeoForge mods would be installed: "
                    + String.join(", ", forgeFamily));
            System.err.println("Add --target-loader forge or --target-loader neoforge to say which loader "
                    + "this game runs. Nothing was changed.");
            return;
        }

        List<String> installed = new ArrayList<>();
        Path processed = gameDir.resolve("retromod-input").resolve("processed");
        for (BatchEntry entry : install) {
            String sourceName = entry.source().getFileName().toString();
            String installedName = installedName(sourceName, isForgeFamily(entry.info()));
            Path target = modsDir.resolve(installedName);
            Path original = processed.resolve(sourceName);
            // Never overwrite: a clash leaves both files where they are.
            Path clash = Files.exists(target, LinkOption.NOFOLLOW_LINKS) ? target
                    : Files.exists(original, LinkOption.NOFOLLOW_LINKS) ? original : null;
            if (clash != null) {
                problems.add(sourceName + ": left in mods/, because " + clash
                        + " already exists. Move that file away and run prepare again.");
                continue;
            }
            stampTranslatedJar(entry.output(), TARGET_MC_VERSION);
            Files.createDirectories(processed);
            Files.move(entry.output(), target);
            try {
                Files.move(entry.source(), original);
            } catch (IOException e) {
                // Both copies in mods/ would load the mod twice, so the translated one goes.
                Files.deleteIfExists(target);
                problems.add(sourceName + ": left in mods/, because it could not be moved to "
                        + processed + " (" + describeFailure(e) + ")");
                continue;
            }
            installed.add(installedName + " (original moved to " + original + ")");
        }

        System.out.println();
        System.out.println("Installed " + installed.size() + " translated jar(s) in " + modsDir + ":");
        installed.forEach(line -> System.out.println("  " + line));
        if (!left.isEmpty()) {
            System.out.println("Left as they were:");
            left.forEach(line -> System.out.println("  " + line));
        }
        if (!problems.isEmpty()) {
            System.out.println("Not installed:");
            problems.forEach(line -> System.out.println("  " + line));
            System.out.println("Fix these and run prepare again. Set RETROMOD_DEBUG=1 for stack traces.");
            return;
        }
        System.out.println();
        System.out.println("The mods folder is ready for Minecraft " + TARGET_MC_VERSION + ".");
        System.out.println("Some mods may still need manual work for APIs that changed substantially.");
    }

    /** The loader whose entry point a {@code --game-registration} batch copies: the target loader, else Fabric. */
    static String gameEntryPointLoader(String targetLoader) {
        if (targetLoader == null) return "fabric";
        String loader = targetLoader.trim().toLowerCase(java.util.Locale.ROOT);
        return "quilt".equals(loader) ? "fabric" : loader;
    }

    /** The value after {@code flag}, or null. */
    private static String optionValue(String[] args, String flag) {
        for (int i = 1; i < args.length - 1; i++) {
            if (flag.equals(args[i])) return args[i + 1];
        }
        return null;
    }

    private static boolean isForgeFamily(ModVersionInfo info) {
        return info != null && ("forge".equalsIgnoreCase(info.modLoaderType())
                || "neoforge".equalsIgnoreCase(info.modLoaderType()));
    }

    /** {@code <base>-retromod.jar}, with a Forge-family base sanitized as the runtime does. */
    static String installedName(String sourceName, boolean forgeFamily) {
        String base = sourceName.endsWith(".jar")
                ? sourceName.substring(0, sourceName.length() - ".jar".length()) : sourceName;
        // Forge derives a module name from the file name, and spaces break it.
        if (forgeFamily) base = base.replaceAll("[^A-Za-z0-9._-]", "_");
        return base + "-retromod.jar";
    }

    /** Retromod's own jar, a bootstrap, or a jar Retromod already translated. */
    private static boolean isRetromodJar(Path jar, ModVersionInfo info) {
        if (info != null && "retromod".equalsIgnoreCase(info.modId())) return true;
        try (JarFile file = new JarFile(jar.toFile(), false)) {
            return file.getEntry("META-INF/retromod/runtime.jar") != null
                    || com.retromod.inplace.TranslatedJarMarkers.isRetromodOutput(file.getManifest());
        } catch (IOException e) {
            return false;
        }
    }

    /** Adds the marks in-place loading reads to a staged jar, creating a manifest if needed. */
    private static void stampTranslatedJar(Path jar, String target) throws IOException {
        Map<String, String> stamps = new LinkedHashMap<>();
        stamps.put(com.retromod.inplace.TranslatedJarMarkers.TRANSFORMED, "true");
        stamps.put(com.retromod.inplace.TranslatedJarMarkers.TARGET_VERSION,
                com.retromod.util.ZipSecurity.sanitizeManifestValue(target));
        Path stamped = jar.resolveSibling(jar.getFileName() + ".stamped");
        try (JarFile in = new JarFile(jar.toFile(), false);
             var out = new java.util.jar.JarOutputStream(Files.newOutputStream(stamped))) {
            // The manifest goes first, as jar readers expect.
            var manifestEntry = in.getJarEntry(JarFile.MANIFEST_NAME);
            byte[] manifest;
            if (manifestEntry != null) {
                try (var input = in.getInputStream(manifestEntry)) {
                    manifest = withManifestAttributes(
                            com.retromod.util.ZipSecurity.safeReadAllBytes(input), stamps);
                }
            } else {
                var created = new java.util.jar.Manifest();
                created.getMainAttributes().put(java.util.jar.Attributes.Name.MANIFEST_VERSION, "1.0");
                stamps.forEach(created.getMainAttributes()::putValue);
                var bytes = new ByteArrayOutputStream();
                created.write(bytes);
                manifest = bytes.toByteArray();
            }
            out.putNextEntry(new java.util.jar.JarEntry(JarFile.MANIFEST_NAME));
            out.write(manifest);
            out.closeEntry();
            int count = 0;
            for (var entries = in.entries(); entries.hasMoreElements(); ) {
                var entry = entries.nextElement();
                if (++count > MAX_ARCHIVE_ENTRY_COUNT) {
                    throw new IOException("prepared jar has more than " + MAX_ARCHIVE_ENTRY_COUNT
                            + " entries: " + jar.getFileName());
                }
                if (entry.getName().equalsIgnoreCase(JarFile.MANIFEST_NAME)) continue;
                out.putNextEntry(new java.util.jar.JarEntry(entry.getName()));
                if (!entry.isDirectory()) {
                    try (var input = in.getInputStream(entry)) {
                        out.write(com.retromod.util.ZipSecurity.safeReadAllBytes(input));
                    }
                }
                out.closeEntry();
            }
        } catch (IOException | RuntimeException e) {
            Files.deleteIfExists(stamped);
            throw e;
        }
        Files.move(stamped, jar, StandardCopyOption.REPLACE_EXISTING);
    }

    /** Removes prepare's staging folder, which holds only jars the batch wrote. */
    private static void deleteStagingFolder(Path staging) {
        try (var walk = Files.walk(staging)) {
            for (Path path : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        } catch (IOException e) {
            System.err.println("Could not remove the staging folder " + staging + " ("
                    + describeFailure(e) + "). It holds only prepare's copies and can be deleted.");
        }
    }
    
    /**
     * Help mod developers update their own mod to a newer MC version: scan the JAR and emit a
     * migration guide of API changes with find-and-replace suggestions for their source.
     */
    private static void devhelpCommand(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("Usage: devhelp <mod.jar> [<version> | --to <version>]");
            System.err.println();
            System.err.println("Scans a mod and reports source changes for a newer Minecraft version.");
            System.err.println();
            System.err.println("Examples:");
            System.err.println("  retromod devhelp mymod-1.21.4.jar");
            System.err.println("  retromod devhelp mymod.jar --to " + TARGET_MC_VERSION);
            System.exit(1);
        }

        Path modPath = Path.of(args[1]);
        if (!Files.exists(modPath)) {
            System.err.println("File not found: " + modPath);
            System.exit(1);
        }

        String targetVersion = devhelpTarget(args, TARGET_MC_VERSION);

        System.out.println();
        System.out.println("Retromod source migration guide");

        ModVersionInfo info = detector.detectVersion(modPath);
        if (info == null) {
            System.err.println("Could not read mod metadata. Is this a valid mod JAR?");
            System.exit(1);
        }

        String sourceVersion = info.targetMcVersion();
        System.out.println("  Mod:    " + info.modId() + " (v" + info.modVersion() + ")");
        System.out.println("  Loader: " + info.modLoaderType());
        System.out.println("  From:   MC " + sourceVersion);
        System.out.println("  To:     MC " + targetVersion);
        System.out.println();

        if (sourceVersion.equals(targetVersion)) {
            System.out.println("This mod already targets " + targetVersion + ".");
            return;
        }

        List<VersionShim> chain = shimRegistry.findShimChain(
            info.modLoaderType(), sourceVersion, targetVersion);

        if (chain.isEmpty()) {
            System.out.println("No migration data is available for " + sourceVersion + " -> " + targetVersion + ".");
            return;
        }

        printSection("Changes from " + sourceVersion + " to " + targetVersion);

        List<StepChanges> steps = registerByStep(RetromodTransformer.getInstance(), chain);
        for (StepChanges step : steps) {
            String[] shimClasses = step.shim().getShimClasses();
            // A step that changed nothing of its own has no section.
            if (step.classes().isEmpty() && step.methods().isEmpty() && shimClasses.length == 0) {
                continue;
            }
            System.out.println("--- " + step.shim().getShimName() + " ---");
            System.out.println();

            if (!step.classes().isEmpty()) {
                System.out.println("  Class renames:");
                for (var entry : step.classes().entrySet()) {
                    String oldName = entry.getKey().replace('/', '.');
                    String newName = entry.getValue().replace('/', '.');
                    System.out.println("    " + oldName);
                    System.out.println("      -> " + newName);
                }
                System.out.println();
            }

            if (!step.methods().isEmpty()) {
                System.out.println("  Method changes:");
                for (var entry : step.methods().entrySet()) {
                    System.out.println("    " + entry.getKey());
                    System.out.println("      -> " + entry.getValue());
                }
                System.out.println();
            }

            if (shimClasses.length > 0) {
                System.out.println("  New shim classes available:");
                for (String cls : shimClasses) {
                    System.out.println("    " + cls);
                }
                System.out.println();
            }
        }

        ChainTotals totals = ChainTotals.of(steps);
        printSection("Summary");
        System.out.println(chain.size() + " version steps");
        System.out.println(totals.classes() + " class renames");
        System.out.println(totals.methods() + " method changes");
        System.out.println();
        System.out.println("To update the source:");
        System.out.println("1. Apply the class and method changes above.");
        System.out.println("2. Update the Minecraft version in the mod metadata.");
        System.out.println("3. Rebuild against the target Minecraft version.");
        System.out.println();
    }

    /** Reads devhelp's target: a version right after the jar or --to, else the shared target. */
    static String devhelpTarget(String[] args, String sharedTarget) {
        String target = sharedTarget;
        for (int i = 2; i < args.length; i++) {
            String argument = args[i];
            boolean takesValue = argument.equals("--to") || argument.equals("--target")
                    || argument.equals("--target-loader");
            if (takesValue && i + 1 >= args.length) {
                throw new IllegalArgumentException(argument + " needs a value after it.");
            }
            if (argument.equals("--to")) {
                target = args[++i];
            } else if (takesValue) {
                // main() applied --target and --target-loader before the command ran.
                i++;
            } else if (i == 2 && !argument.startsWith("--")) {
                // The command list shows the version right after the jar.
                target = argument;
            } else {
                System.err.println("Ignoring unknown argument: " + argument);
            }
        }
        return target;
    }

    /** Score a mod JAR for compatibility with the target MC version. */
    private static void scoreCommand(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("Usage: score <mod.jar|dir> [--mc-jar <path>] [--fabric-api <path>] [--verbose] [--json <out>]");
            System.err.println("       a directory scores every jar in one JVM; --json dumps residual missing members for aggregation");
            System.exit(1);
        }

        Path modPath = Path.of(args[1]);
        if (!Files.exists(modPath)) {
            System.err.println("File not found: " + modPath);
            System.exit(1);
        }

        boolean verbose = false;
        Path mcJarPath = null;
        Path fabricApiPath = null;
        Path jsonOut = null;

        for (int i = 2; i < args.length; i++) {
            switch (args[i]) {
                case "--verbose", "-v" -> verbose = true;
                case "--mc-jar" -> {
                    if (i + 1 < args.length) mcJarPath = Path.of(args[++i]);
                }
                case "--fabric-api" -> {
                    if (i + 1 < args.length) fabricApiPath = Path.of(args[++i]);
                }
                case "--json" -> {
                    if (i + 1 < args.length) jsonOut = Path.of(args[++i]);
                }
            }
        }

        mcJarPath = scoreMinecraftJar(mcJarPath);

        RetromodTransformer transformer = RetromodTransformer.getInstance();
        for (VersionShim shim : shimRegistry.getAllShims()) {
            shim.registerRedirects(transformer);
        }
        com.retromod.polyfill.PolyfillRegistry polyfillRegistry = new com.retromod.polyfill.PolyfillRegistry();
        polyfillRegistry.loadAndRegister(transformer);

        ModScorer scorer = new ModScorer(transformer);

        if (mcJarPath == null) {
            System.err.println("Warning: no installed Minecraft " + TARGET_MC_VERSION
                    + " client jar was found, so every Minecraft reference counts as missing.");
            System.err.println("  Pass --mc-jar <path> to score against a client jar.");
        } else if (Files.exists(mcJarPath)) {
            // Name the full path, because an installed jar may have been picked automatically.
            System.err.println("Loading MC index from: " + mcJarPath);
            scorer.loadMcJar(mcJarPath);
        } else {
            System.err.println("Warning: MC JAR not found at " + mcJarPath);
            System.err.println("  Use --mc-jar <path> to specify the Minecraft client JAR");
        }

        if (fabricApiPath != null && Files.exists(fabricApiPath)) {
            System.err.println("Loading Fabric API index from: " + fabricApiPath.getFileName());
            scorer.loadFabricApiJar(fabricApiPath);
        }

        // Reuse the loaded index for every jar so large corpus scans stay fast.
        if (Files.isDirectory(modPath)) {
            scoreDirectory(scorer, modPath, jsonOut);
            return;
        }

        ModVersionInfo info = detector.detectVersion(modPath);

        System.err.println("Analyzing: " + modPath.getFileName());
        ModScorer.ScoreResult result = scorer.analyze(modPath, info);

        String modName = info != null && info.modId() != null
                ? info.modId() + " " + (info.modVersion() != null ? info.modVersion() : "")
                : modPath.getFileName().toString();
        String sourceLine = info != null && info.targetMcVersion() != null
                ? info.modLoaderType() + " " + info.targetMcVersion()
                : "unknown";

        System.out.println();
        System.out.println("Retromod compatibility score");
        System.out.println("Mod: " + modName.trim());
        System.out.println("Source: " + sourceLine);
        System.out.println("Target: Minecraft " + TARGET_MC_VERSION);
        System.out.println("Overall: " + result.overallScore + "/100");
        System.out.println();
        System.out.printf("Class references: %d/%d resolvable, %d%% (%s)%n",
                result.resolvableClasses, result.totalClasses, result.classScore,
                scoreStatus(result.classScore));
        System.out.printf("Method calls: %d/%d redirectable, %d%% (%s)%n",
                result.resolvableMethods + result.redirectedMethods, result.totalMethods, result.methodScore,
                scoreStatus(result.methodScore));
        System.out.printf("Field accesses: %d/%d resolvable, %d%% (%s)%n",
                result.resolvableFields + result.redirectedFields, result.totalFields, result.fieldScore,
                scoreStatus(result.fieldScore));
        System.out.printf("Mixin targets: %d/%d valid, %d%% (%s)%n",
                result.validMixins, result.totalMixins, result.mixinScore,
                scoreStatus(result.mixinScore));
        System.out.println("Summary: " + result.getVerdict());
        System.out.println();

        if (verbose) {
            if (!result.missingClasses.isEmpty()) {
                System.out.println("Missing classes (" + result.missingClasses.size() + "):");
                for (String cls : result.missingClasses) {
                    System.out.println("  - " + cls.replace('/', '.'));
                }
                System.out.println();
            }

            if (!result.missingMethods.isEmpty()) {
                System.out.println("Unresolvable method calls (" + result.missingMethods.size() + "):");
                int shown = 0;
                for (String m : result.missingMethods) {
                    System.out.println("  - " + m);
                    if (++shown >= 50) {
                        System.out.println("  ... and " + (result.missingMethods.size() - shown) + " more");
                        break;
                    }
                }
                System.out.println();
            }

            if (!result.missingFields.isEmpty()) {
                System.out.println("Unresolvable field accesses (" + result.missingFields.size() + "):");
                for (String f : result.missingFields) {
                    System.out.println("  - " + f);
                }
                System.out.println();
            }

            if (!result.brokenMixins.isEmpty()) {
                System.out.println("Broken Mixin targets (" + result.brokenMixins.size() + "):");
                for (String m : result.brokenMixins) {
                    System.out.println("  - " + m);
                }
                System.out.println();
            }

            if (!result.missingClasses.isEmpty() || !result.missingMethods.isEmpty()) {
                System.out.println("Suggestions:");
                boolean hasFabricMissing = result.missingClasses.stream()
                        .anyMatch(c -> c.startsWith("net/fabricmc/"));
                boolean hasNbtMissing = result.missingClasses.stream()
                        .anyMatch(c -> c.contains("nbt") || c.contains("Nbt"));
                boolean hasRenderMissing = result.missingMethods.stream()
                        .anyMatch(m -> m.contains("render") || m.contains("Render") || m.contains("GlStateManager"));

                if (hasFabricMissing) {
                    System.out.println("  - Enable Fabric API polyfills (fabric_api category)");
                }
                if (hasNbtMissing) {
                    System.out.println("  - Enable NBT polyfill for removed NBT classes");
                }
                if (hasRenderMissing) {
                    System.out.println("  - Enable rendering polyfill for GlStateManager/RenderType changes");
                }
                if (result.missingClasses.size() > 10) {
                    System.out.println("  - This mod may need manual porting for heavily changed APIs");
                }
                System.out.println();
            }
        }
    }

    /** Score every transformed jar in a directory and optionally write missing references as JSON. */
    private static void scoreDirectory(ModScorer scorer, Path dir, Path jsonOut) throws Exception {
        java.util.List<Path> jars = new ArrayList<>();
        try (var s = Files.list(dir)) {
            s.filter(p -> p.toString().endsWith(".jar")).sorted().forEach(jars::add);
        }
        com.google.gson.JsonArray arr = new com.google.gson.JsonArray();
        for (Path jar : jars) {
            try {
                ModVersionInfo info = detector.detectVersion(jar);
                ModScorer.ScoreResult r = scorer.analyze(jar, info);
                com.google.gson.JsonObject o = new com.google.gson.JsonObject();
                o.addProperty("jar", jar.getFileName().toString());
                o.addProperty("overallScore", r.overallScore);
                o.add("missingClasses", strArray(r.missingClasses));
                o.add("missingMethods", strArray(r.missingMethods));
                o.add("missingFields", strArray(r.missingFields));
                arr.add(o);
                System.err.println(String.format("scored %-52s %3d/100  (%dC %dM %dF)",
                        jar.getFileName(), r.overallScore,
                        r.missingClasses.size(), r.missingMethods.size(), r.missingFields.size()));
            } catch (Exception e) {
                System.err.println("skip " + jar.getFileName() + ": " + e);
            }
        }
        if (jsonOut != null) {
            Files.writeString(jsonOut,
                    new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(arr));
            System.err.println("wrote " + jsonOut + " (" + arr.size() + " jars)");
        }
    }

    private static com.google.gson.JsonArray strArray(java.util.List<String> list) {
        com.google.gson.JsonArray a = new com.google.gson.JsonArray();
        for (String s : list) a.add(s);
        return a;
    }

    private static String scoreStatus(int score) {
        if (score >= 75) {
            return "good";
        }
        if (score >= 50) {
            return "needs review";
        }
        return "poor";
    }

    /** Analyze a crash log or game log and report (or, with --apply, apply) auto-fixes. */
    private static void autofixCommand(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("Usage: autofix <log-file> [--apply]");
            System.err.println();
            System.err.println("  <log-file>   Path to a crash report or latest.log");
            System.err.println("  --apply      Apply fixes to the transformer (registers redirects)");
            System.err.println();
            System.err.println("Examples:");
            System.err.println("  retromod autofix logs/latest.log");
            System.err.println("  retromod autofix crash-reports/crash-2026-04-07.txt --apply");
            System.exit(1);
        }

        Path logFile = Path.of(args[1]);
        boolean apply = args.length > 2 && "--apply".equals(args[2]);

        if (!Files.exists(logFile)) {
            System.err.println("File not found: " + logFile);
            System.exit(1);
        }

        System.out.println();
        System.out.println("Retromod log analysis");
        System.out.println("Log file: " + logFile);
        System.out.println("Mode: " + (apply ? "apply fixes" : "dry run"));
        System.out.println();

        com.retromod.core.AutoFixEngine engine = new com.retromod.core.AutoFixEngine();

        List<com.retromod.core.AutoFixEngine.AppliedFix> fixes;
        if (apply) {
            // The fix engine needs the same redirect context as a normal transform.
            RetromodTransformer transformer = RetromodTransformer.getInstance();
            for (VersionShim shim : shimRegistry.getAllShims()) {
                try {
                    shim.registerRedirects(transformer);
                } catch (Exception e) {
                    // A broken optional shim should not stop log analysis.
                }
            }
            fixes = engine.analyzeAndFix(logFile, transformer);
        } else {
            fixes = engine.analyzeOnly(logFile);
        }

        if (fixes.isEmpty()) {
            System.out.println("  No actionable errors found in the log.");
            System.out.println();
            System.out.println("  If you expected fixes, check that:");
            System.out.println("  - The log file contains actual error messages");
            System.out.println("  - The errors are from mod compatibility issues (not config errors)");
            System.out.println();
            return;
        }

        System.out.println("Found " + fixes.size() + " actionable error(s):");
        System.out.println();

        // Group related fixes so repeated errors are easier to scan.
        Map<String, List<com.retromod.core.AutoFixEngine.AppliedFix>> byType = new LinkedHashMap<>();
        for (com.retromod.core.AutoFixEngine.AppliedFix fix : fixes) {
            byType.computeIfAbsent(fix.errorType(), k -> new ArrayList<>()).add(fix);
        }

        for (Map.Entry<String, List<com.retromod.core.AutoFixEngine.AppliedFix>> entry : byType.entrySet()) {
            printSection(entry.getKey() + " (" + entry.getValue().size() + " occurrence(s))");

            for (com.retromod.core.AutoFixEngine.AppliedFix fix : entry.getValue()) {
                System.out.println("  Problem: " + fix.description());
                System.out.println("  " + (apply ? "Action:" : "Suggestion:") + " " + fix.action());
                System.out.println();
            }
        }

        if (apply) {
            System.out.println(fixes.size() + " fix(es) applied.");
            System.out.println("Run this to rebuild the affected mods:");
            System.out.println("  retromod batch <mods-folder> --aot");
        } else {
            System.out.println(fixes.size() + " fix(es) suggested.");
            System.out.println("To apply them, run:");
            System.out.println("  retromod autofix " + logFile + " --apply");
        }
        System.out.println();
    }

    /**
     * Removes each {@code --host-jar <jar>} pair from {@code args} and reads those jars, after the
     * {@code --mc-jar}, as the host's own classes, such as NeoForge's universal and loader jars for a
     * NeoForge target. Without them, an offline translation cannot see a loader class the game would find.
     */
    static String[] applyHostJars(String[] args) {
        List<String> rest = new ArrayList<>();
        List<java.net.URL> jars = new ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            if (!"--host-jar".equals(args[i])) {
                rest.add(args[i]);
                continue;
            }
            if (i + 1 >= args.length) {
                System.err.println("--host-jar needs a jar path, such as the loader's universal jar.");
                System.exit(1);
            }
            Path jar = Path.of(args[++i]);
            if (!Files.isRegularFile(jar)) {
                System.err.println("Host jar not found: " + jar + ". Pass the path of a jar the target loader ships.");
                System.exit(1);
            }
            try {
                jars.add(jar.toUri().toURL());
            } catch (java.net.MalformedURLException e) {
                System.err.println("Could not read host jar " + jar + ": " + e.getMessage());
                System.exit(1);
            }
        }
        if (!jars.isEmpty()) {
            // The --mc-jar comes first, so Minecraft's own classes answer as in the game. An obfuscated
            // pre-26.1 jar holds none of the names the checks ask for, so it changes nothing.
            Path gameJar = null;
            for (int i = 0; i < rest.size() - 1; i++) {
                if ("--mc-jar".equals(rest.get(i))) gameJar = Path.of(rest.get(i + 1));
            }
            if (gameJar != null && Files.isRegularFile(gameJar)) {
                try {
                    java.net.URL game = gameJar.toUri().toURL();
                    if (!jars.contains(game)) jars.add(0, game);
                } catch (java.net.MalformedURLException e) {
                    System.err.println("Could not read the game jar " + gameJar + " as a host jar: " + e.getMessage());
                }
            }
            // Only class files are read from these jars; no class is loaded from them.
            com.retromod.core.ClassResourceInspector.setOfflineHost(
                    new java.net.URLClassLoader(jars.toArray(java.net.URL[]::new), null));
            System.out.println("Reading " + jars.size() + " host jar(s) as the target loader's classes");
        }
        return rest.toArray(String[]::new);
    }

    private static void printUsage() {
        System.out.println("Retromod CLI " + VERSION);
        System.out.println("Update older Fabric, NeoForge, and Forge mods for newer Minecraft versions.");
        System.out.println("Default target: Minecraft " + DEFAULT_TARGET_MC_VERSION);
        System.out.println();
        System.out.println("Usage: retromod <command> [options]");
        System.out.println();
        System.out.println("Commands:");
        System.out.println("  analyze <mod.jar>              Inspect metadata and scan the jar");
        System.out.println("  transform <mod.jar>            Update one mod");
        System.out.println("  aot <mod.jar>                  Prepare one mod ahead of launch");
        System.out.println("  batch <folder>                 Update every mod in a folder");
        System.out.println("  prepare <game-dir>             Translate the old mods in a game's mods folder");
        System.out.println("  resourcepack <pack>            Update one resource pack");
        System.out.println("  legacy <mod.jar>               Use the legacy transform path");
        System.out.println("  embed <mod.jar>                Add required replacement APIs");
        System.out.println("  score <path>                   Score one mod or a mod folder");
        System.out.println("  gaps <folder>                  Report unresolved references");
        System.out.println("  mixin-scan <path>...           Inventory mixin targets");
        System.out.println("  devhelp <mod.jar> [target]     Show source changes a mod may need");
        System.out.println("  autofix <log-file>             Suggest fixes from a crash log");
        System.out.println("  diff <loader> <v1> <v2>        Compare two version points");
        System.out.println("  shims                          List registered shims");
        System.out.println("  overrides <game-dir>           Write Fabric dependency overrides");
        System.out.println("  export <game-dir>              Copy translated mods out of the cache");
        System.out.println("  cache status|clear <game-dir>  Show or clear translated mods");
        System.out.println("  archive <action>               Manage API archives");
        System.out.println("  loader-api-coverage            Report the Fabric API runtime coverage");
        System.out.println("  help                           Show this help");
        System.out.println("  version                        Show the CLI version");
        System.out.println();
        System.out.println("Options:");
        System.out.println("  --target <version>             Choose the target Minecraft version");
        System.out.println("  --target-loader <loader>       Choose an offline loader migration");
        System.out.println("  --output <path>                Choose the output file or folder");
        System.out.println("  --mc-jar <path>                Enable exact automatic Mixin translation offline");
        System.out.println("  --host-jar <path>              Read a loader jar as the host's classes (repeatable)");
        System.out.println("  --aot                          Prepare bytecode ahead of launch");
        System.out.println("  --verify                       Check unresolved references");
        System.out.println("  --game-registration            Make batch register what the loader's entry point does in game");
        System.out.println("  --skip-risky                   Make aot skip a mod whose scan scores "
                + ModComplexityAnalyzer.SKIP_SCORE + " or more");
        System.out.println("  --force                        Accepted for older scripts. It changes nothing");
        System.out.println("  --loader-api-runtime <value>   auto, true or false for the loader API runtime");
        System.out.println("  --allow-huge-jars              Translate jars that unpack to over 25 GB once they pass the archive check");
        System.out.println("  --allow-unverified-jars        Also translate jars over 1 GB whose archive check failed (possible zip bombs)");
        System.out.println();
        System.out.println("Examples:");
        System.out.println("  retromod prepare ~/.minecraft --target " + TARGET_MC_VERSION
                + " --target-loader neoforge");
        System.out.println("  retromod batch ./mods --aot --verify");
        System.out.println("  retromod transform oldmod.jar --target " + TARGET_MC_VERSION
                + " --mc-jar minecraft-client.jar");
        System.out.println("  retromod resourcepack old-pack.zip --target "
                + TARGET_MC_VERSION);
        System.out.println("  retromod devhelp mymod.jar " + TARGET_MC_VERSION);
    }

    /** Writes the loader API runtime coverage report. */
    static void loaderApiCoverageCommand(String[] args) throws Exception {
        String loader = "fabric";
        List<String> hosts = com.retromod.loaderapi.coverage.LoaderApiCoverage.DEFAULT_HOSTS;
        Path status = Path.of("docs-dev", "loader-api", "fabric-26x-status.tsv");
        Path usage = null;
        Path out = Path.of("target", "loader-api-coverage");
        for (int i = 1; i < args.length; i++) {
            switch (args[i]) {
                case "--loader" -> loader = args[++i];
                case "--hosts" -> hosts = List.of(args[++i].split(","));
                case "--status" -> status = Path.of(args[++i]);
                case "--usage" -> usage = Path.of(args[++i]);
                case "--out" -> out = Path.of(args[++i]);
                default -> {
                    System.err.println("Unknown option: " + args[i]);
                    System.err.println("Usage: loader-api-coverage [--loader fabric] [--hosts 26.1,26.2,26.3,26.4] "
                            + "[--status <status.tsv>] [--usage <ranked-members.tsv>] [--out <folder>]");
                    System.exit(1);
                }
            }
        }
        if (!"fabric".equals(loader)) {
            System.err.println("Only --loader fabric has a loader API runtime so far.");
            System.exit(1);
        }
        if (!Files.isRegularFile(status)) {
            System.err.println("Retromod could not find the status table at " + status + ".");
            System.err.println("Run this from a Retromod source checkout, or pass --status <file>.");
            System.exit(1);
        }
        var rows = com.retromod.loaderapi.coverage.LoaderApiCoverage.readStatus(status);
        Map<String, Integer> counts = usage == null ? Map.of()
                : com.retromod.loaderapi.coverage.LoaderApiCoverage.readUsage(usage);
        rows = com.retromod.loaderapi.coverage.LoaderApiCoverage.applyUsage(rows, counts);
        var report = com.retromod.loaderapi.coverage.LoaderApiCoverage.generate(rows, hosts, counts);
        com.retromod.loaderapi.coverage.LoaderApiCoverage.write(report, out);
        for (String host : hosts) {
            System.out.println("Minecraft " + host + ": " + report.totals(host));
            int unmatched = report.unmatchedUsage().getOrDefault(host, List.of()).size();
            if (unmatched > 0) {
                System.out.println("  " + unmatched + " usage key(s) match no host member and no "
                        + "status row; see fabric-26x-unmatched.tsv");
            }
        }
        System.out.println("Report: " + out.resolve("fabric-26x.md"));
    }

    /** Copies translated mods out of a game's in-place cache so they can be shared. */
    static void exportCommand(String[] args) throws Exception {
        if (args.length < 2 || args[1].startsWith("--")) {
            System.err.println("Usage: export <game-dir> [--mod <id-or-file>]... "
                    + "[--output <folder>]");
            System.err.println("  --mod            Export only this mod id or original file name");
            System.err.println("  --output         Folder for the jars (default: <game-dir>/"
                    + com.retromod.inplace.CacheTools.EXPORT_FOLDER + ")");
            System.err.println("  --target, --target-loader   Choose the cache when the game "
                    + "has more than one");
            System.exit(1);
        }
        Path gameDir = Path.of(args[1]);
        Path output = null;
        String loader = null;
        List<String> selectors = new ArrayList<>();
        for (int i = 2; i < args.length; i++) {
            String option = args[i];
            if ((option.equals("--output") || option.equals("--mod")
                    || option.equals("--target") || option.equals("--target-loader"))
                    && i + 1 >= args.length) {
                System.err.println(option + " needs a value");
                System.exit(1);
            }
            switch (option) {
                case "--output" -> output = Path.of(args[++i]);
                case "--mod" -> selectors.add(args[++i]);
                case "--target-loader" -> loader = args[++i];
                // Read by main() before the command runs.
                case "--target" -> i++;
                default -> System.err.println("Ignoring unknown option: " + option);
            }
        }
        // --target and --target-loader choose the cache when the game has more than one.
        com.retromod.inplace.CacheTools.Host host = com.retromod.inplace.CacheTools.chooseHost(
                gameDir, loader, targetMcVersionExplicit ? TARGET_MC_VERSION : null);
        Path outputDir = output != null ? output
                : gameDir.resolve(com.retromod.inplace.CacheTools.EXPORT_FOLDER);
        // The cache is read, never changed, and no transform runs, so each copy is exactly
        // what that game loads.
        com.retromod.inplace.CacheTools.ExportResult result =
                com.retromod.inplace.CacheTools.export(gameDir, host, outputDir, selectors);

        // Report what was copied, what was skipped and why, and each --mod that matched nothing.
        if (result.exported().isEmpty()) {
            System.out.println("No translated mods were exported for " + host.displayName() + ".");
        } else {
            System.out.println("Exported " + result.exported().size() + " translated "
                    + (result.exported().size() == 1 ? "mod" : "mods") + " for "
                    + host.displayName() + " to " + result.outputDir() + ":");
            for (Path jar : result.exported()) {
                System.out.println("  " + jar.getFileName());
            }
        }
        if (!result.skipped().isEmpty()) {
            System.out.println("Not exported:");
            for (com.retromod.inplace.CacheTools.Skipped skipped : result.skipped()) {
                System.out.println("  " + skipped.sourceName() + ": " + skipped.reason());
            }
        }
        for (String unmatched : result.unmatched()) {
            System.out.println("No mod in the cache matches " + unmatched + ".");
        }
        if (!result.exported().isEmpty()) {
            System.out.println();
            System.out.println(exportNote(host));
        }
        if (result.exported().isEmpty()) System.exit(1);
    }

    /** The limits of a shared jar, printed after every export. */
    static String exportNote(com.retromod.inplace.CacheTools.Host host) {
        String setup = com.retromod.inplace.CacheTools.loaderName(host.loader())
                + " on Minecraft " + host.minecraft();
        return "Each exported jar is translated for " + setup + ". A game you share one "
                + "with needs " + setup + " and Retromod for that loader and version, because "
                + "a translated jar can call Retromod's code. Put it in that game's mods/ "
                + "folder. Retromod loads it as it is.";
    }

    /** Shows or clears the in-place cache of one game directory. */
    static void cacheCommand(String[] args) throws Exception {
        if (args.length < 3 || !(args[1].equalsIgnoreCase("status")
                || args[1].equalsIgnoreCase("clear"))) {
            System.err.println("Usage: cache status <game-dir>");
            System.err.println("       cache clear <game-dir>");
            System.exit(1);
        }
        Path gameDir = Path.of(args[2]);
        // clear removes the cache, unless a game is using it.
        if (args[1].equalsIgnoreCase("clear")) {
            com.retromod.inplace.CacheTools.ClearResult result =
                    com.retromod.inplace.CacheTools.clear(gameDir);
            if (result.busy()) {
                System.err.println("A game is using " + gameDir.resolve("retromod-cache")
                        + ". Close it and try again.");
                System.exit(1);
            }
            if (result.removed().isEmpty()) {
                System.out.println("There are no translated mods to clear.");
            } else {
                System.out.println("Cleared Retromod's translated mods. The next launch "
                        + "translates old mods again and asks for one restart.");
            }
            return;
        }

        // status prints one report for each loader and Minecraft version cached in this game.
        List<com.retromod.inplace.CacheTools.Host> hosts =
                com.retromod.inplace.CacheTools.hosts(gameDir);
        if (hosts.isEmpty()) {
            System.out.println("No translated mods in " + gameDir.resolve("retromod-cache")
                    + ".");
        }
        for (com.retromod.inplace.CacheTools.Host host : hosts) {
            printCacheReport(com.retromod.inplace.CacheTools.report(gameDir, host));
        }
        // Jars that rewrite mode or the file picker put in mods/ are outside the cache, so they
        // are listed separately.
        List<com.retromod.inplace.CacheTools.RewriteOutput> outputs =
                com.retromod.inplace.CacheTools.rewriteOutputs(gameDir);
        if (!outputs.isEmpty()) {
            System.out.println();
            System.out.println("Translated jars in mods/ from rewrite mode, the file picker, or "
                    + "the CLI: " + outputs.size());
            Path game = gameDir.toRealPath();
            for (com.retromod.inplace.CacheTools.RewriteOutput output : outputs) {
                String original = output.original()
                        .map(path -> "original: " + game.relativize(path))
                        .orElse("original not found");
                System.out.println("  mods/" + output.jar().getFileName() + " (" + original
                        + ")");
            }
            System.out.println("They keep loading as they are. To let in-place mode handle one "
                    + "instead, delete it from mods/ and put its original in mods/.");
        }
    }

    /** Prints one cache's counts, then a line for each mod in it. */
    private static void printCacheReport(com.retromod.inplace.CacheTools.Report report) {
        com.retromod.inplace.CacheEntry.Status ok = com.retromod.inplace.CacheEntry.Status.OK;
        System.out.println(report.host().displayName() + ": "
                + report.count(ok) + " translated, "
                + (report.count(com.retromod.inplace.CacheEntry.Status.PENDING)
                        + report.count(com.retromod.inplace.CacheEntry.Status.RETRY)
                        + report.count(com.retromod.inplace.CacheEntry.Status.STARTED))
                + " waiting, "
                + report.count(com.retromod.inplace.CacheEntry.Status.FAILED) + " failed");
        if (!report.consistent()) {
            System.out.println("  The next launch rebuilds this cache. It was written by "
                    + "another Retromod build or setting.");
        }
        for (com.retromod.inplace.CacheEntry entry : report.entries()) {
            String state = switch (entry.status()) {
                case OK -> "translated";
                case PENDING, RETRY, STARTED -> "waiting";
                case FAILED -> "failed";
                case SKIPPED -> "skipped";
                case AWAITING_APPROVAL -> "held";
            };
            StringBuilder line = new StringBuilder("  ")
                    .append(String.format("%-11s", state)).append(entry.sourceName());
            if (entry.status() == ok) line.append(" -> ").append(entry.file());
            if (entry.failure() != null) line.append(": ").append(entry.failure());
            System.out.println(line);
        }
    }

    /** Updates one resource pack without requiring a staged game instance. */
    static void resourcePackCommand(String[] args) throws Exception {
        Path packPath = null;
        Path outputDir = null;

        for (int i = 1; i < args.length; i++) {
            String argument = args[i];
            if ("--output".equals(argument)) {
                if (i + 1 >= args.length) {
                    throw new IllegalArgumentException("--output requires a directory");
                }
                outputDir = Path.of(args[++i]);
            } else if ("--target".equals(argument)) {
                if (i + 1 >= args.length) {
                    throw new IllegalArgumentException("--target requires a Minecraft version");
                }
                i++;
            } else if (argument.startsWith("--")) {
                throw new IllegalArgumentException("Unknown resourcepack option: " + argument);
            } else if (packPath == null) {
                packPath = Path.of(argument);
            } else {
                throw new IllegalArgumentException("resourcepack accepts one input pack");
            }
        }

        if (packPath == null) {
            throw new IllegalArgumentException(
                    "Usage: resourcepack <pack.zip|folder> [--output <folder>] "
                            + "[--target <version>]");
        }

        Path absolutePack = packPath.toAbsolutePath().normalize();
        if (outputDir == null) {
            Path parent = absolutePack.getParent();
            if (parent == null) parent = Path.of(".").toAbsolutePath().normalize();
            outputDir = parent.resolve("retromod-output/resourcepacks");
        }

        ResourcePackTransformer transformer = new ResourcePackTransformer(TARGET_MC_VERSION);
        int sourceFormat = transformer.getPackFormat(absolutePack);
        if (sourceFormat < 0) {
            throw new IllegalArgumentException(
                    "Could not read resource-pack metadata: " + absolutePack);
        }

        System.out.println("Resource pack: " + absolutePack.getFileName());
        System.out.println("Source pack format: " + sourceFormat);
        System.out.println("Target: Minecraft " + TARGET_MC_VERSION);
        Path result = transformResourcePack(
                absolutePack, outputDir.toAbsolutePath().normalize(), transformer);
        System.out.println("Output: " + result);
    }

    static Path transformResourcePack(Path packPath, Path outputDir,
                                      ResourcePackTransformer transformer) throws IOException {
        Path source = packPath.toAbsolutePath().normalize();
        Path destinationDirectory = outputDir.toAbsolutePath().normalize();
        if (!Files.exists(source, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Resource pack not found: " + source);
        }
        if (Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS)
                && destinationDirectory.startsWith(source)) {
            throw new IOException("Resource-pack output cannot be inside the source pack: "
                    + destinationDirectory);
        }

        boolean transform = transformer.needsTransformation(source);
        String sourceName = source.getFileName().toString();
        String outputName = transform ? transformedResourcePackName(sourceName) : sourceName;
        Path plannedOutput = destinationDirectory.resolve(outputName).normalize();
        if (!plannedOutput.startsWith(destinationDirectory)) {
            throw new IOException("Resource-pack output escapes its directory: " + plannedOutput);
        }
        if (Files.exists(plannedOutput, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Resource-pack output already exists: " + plannedOutput);
        }
        return transformer.transformPack(source, destinationDirectory);
    }

    private static String transformedResourcePackName(String sourceName) {
        String base = sourceName.toLowerCase(Locale.ROOT).endsWith(".zip")
                ? sourceName.substring(0, sourceName.length() - 4)
                : sourceName;
        return base + "-retromod.zip";
    }

    /**
     * Inventory the mixin injectors across one or more mod JARs (or directories recursed for
     * {@code *.jar}). Reads {@code @Mixin}/injector annotations with ASM and emits the frozen JSON
     * schema the mixin-discovery Python tools consume, plus a human summary and a top-N table.
     */
    private static void mixinScanCommand(String[] args) throws Exception {
        List<Path> inputs = new ArrayList<>();
        Path jsonOut = null;
        int topN = 20;

        for (int i = 1; i < args.length; i++) {
            String a = args[i];
            if ("--json".equals(a)) {
                if (i + 1 >= args.length) { System.err.println("--json needs a path"); System.exit(1); }
                jsonOut = Path.of(args[++i]);
            } else if ("--top".equals(a)) {
                if (i + 1 >= args.length) { System.err.println("--top needs a number"); System.exit(1); }
                try {
                    topN = Integer.parseInt(args[++i].trim());
                } catch (NumberFormatException e) {
                    System.err.println("--top expects an integer, got: " + args[i]);
                    System.exit(1);
                }
            } else if (a.startsWith("--")) {
                // consumed elsewhere (e.g. --target); ignore unknown flags here
            } else {
                inputs.add(Path.of(a));
            }
        }

        if (inputs.isEmpty()) {
            System.err.println("Usage: mixin-scan <dir-or-jar>... [--json <out>] [--top N]");
            System.exit(1);
        }

        MixinScanner.ScanResult result = MixinScanner.scan(inputs);
        MixinScanner.printSummary(result, topN, System.out);

        if (jsonOut != null) {
            String json = MixinScanner.toJson(result);
            if (jsonOut.getParent() != null) {
                Files.createDirectories(jsonOut.getParent());
            }
            Files.writeString(jsonOut, json, java.nio.charset.StandardCharsets.UTF_8);
            System.out.println("Wrote JSON: " + jsonOut + " (" + result.records.size() + " records)");
        }
    }

    /**
     * Produce a cross-mod gap report: for every mod JAR in the folder, transform its classes,
     * verify each against the target MC index, and aggregate unresolved-reference findings ranked
     * by how many mods are affected. Diagnostic only; runs in-memory and modifies nothing on disk.
     */
    private static void gapsCommand(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("Usage: gaps <mods-folder> [--mc-jar <path>] [--output <file>]");
            System.err.println("  --mc-jar   Path to target Minecraft JAR (required for verification)");
            System.err.println("  --output   Write the report to this file instead of stdout");
            System.exit(1);
        }

        Path modsFolder = Path.of(args[1]);
        if (!Files.isDirectory(modsFolder)) {
            System.err.println("Not a directory: " + modsFolder);
            System.exit(1);
        }

        Path mcJar = null;
        Path outputPath = null;
        for (int i = 2; i < args.length; i++) {
            switch (args[i]) {
                case "--mc-jar" -> {
                    if (i + 1 >= args.length) { System.err.println("--mc-jar needs a path"); System.exit(1); }
                    mcJar = Path.of(args[++i]);
                }
                case "--output" -> {
                    if (i + 1 >= args.length) { System.err.println("--output needs a path"); System.exit(1); }
                    outputPath = Path.of(args[++i]);
                }
                // Consumed by the global parser before the command runs, and the report header
                // shows the version it settled on. Warning that it is ignored says the opposite of
                // what happened, and reads as though the report came out against the wrong target.
                case "--target" -> i++;
                default -> System.err.println("Ignoring unknown flag: " + args[i]);
            }
        }

        // The transformer reads the verify flag at class-init time, so the property must be
        // set before launch; bail with instructions otherwise.
        if (!RetromodTransformer.isVerificationEnabled()) {
            System.err.println("Reference verification is not enabled.");
            System.err.println("Re-run with: -Dretromod.verifyTransforms=true");
            System.err.println("For Maven, add the same property to the exec command.");
            System.exit(2);
        }

        RetromodTransformer transformer = RetromodTransformer.getInstance();
        transformer.setTargetMcVersion(TARGET_MC_VERSION);

        // Wire Fabric intermediary->Mojang mappings; without them a Fabric mod's intermediary
        // names go untouched and show up as "missing", filling the report with noise.
        com.retromod.mapping.IntermediaryToMojangMapper.applyTo(transformer);

        if (mcJar != null) {
            if (!Files.exists(mcJar)) {
                System.err.println("MC JAR not found: " + mcJar);
                System.exit(1);
            }
            transformer.initFuzzyResolver(mcJar);
        } else {
            System.err.println("WARN: no --mc-jar supplied; verification will skip all classes");
            System.err.println("      (the fuzzy resolver has no MC index to check against)");
        }

        com.retromod.core.verify.CrossModGapReport aggregated =
                new com.retromod.core.verify.CrossModGapReport(TARGET_MC_VERSION);

        int modsProcessed = 0;
        int modsFailed = 0;

        try (var stream = Files.list(modsFolder)) {
            for (Path jar : (Iterable<Path>) stream::iterator) {
                if (!jar.toString().endsWith(".jar")) continue;
                // honor mod-author opt-out even though gaps only reads + verifies
                if (com.retromod.util.OptOutCheck.isOptedOut(jar)) {
                    com.retromod.util.OptOutCheck.logSkipped(jar);
                    continue;
                }
                System.out.println("[gaps] scanning " + jar.getFileName());
                try {
                    com.retromod.core.verify.VerificationReport perMod = verifyOneMod(transformer, jar);
                    if (perMod != null) {
                        aggregated.merge(perMod);
                        modsProcessed++;
                    }
                } catch (Exception e) {
                    System.err.println("  failed: " + describeFailure(e));
                    modsFailed++;
                }
            }
        }

        System.out.println();
        System.out.printf("Processed %d mod%s (%d failed)%n",
                modsProcessed, modsProcessed == 1 ? "" : "s", modsFailed);
        System.out.println();

        StringBuilder out = new StringBuilder();
        aggregated.writeTo(out);

        if (outputPath != null) {
            Files.writeString(outputPath, out.toString());
            System.out.println("Report written to " + outputPath);
        } else {
            System.out.println(out);
        }
    }

    /**
     * Open one mod JAR, transform + verify each class, return the per-mod report. In-memory only.
     * Reads all classes, transforms, optionally synthesizes bridges and matches patterns, then
     * verifies the final bytecode. Each optional step is gated by its own {@code -Dretromod.*} flag.
     */
    private static com.retromod.core.verify.VerificationReport verifyOneMod(
            RetromodTransformer transformer, Path jarPath) throws Exception {

        ModVersionInfo info = detector.detectVersion(jarPath);
        String modId = info != null ? info.modId() : jarPath.getFileName().toString();

        // First pass: enumerate every class so the verifier doesn't flag mod-internal refs
        // as "missing from MC".
        java.util.Set<String> modOwnClasses = new java.util.HashSet<>();
        java.util.Map<String, byte[]> classBytesByName = new java.util.LinkedHashMap<>();

        try (java.util.jar.JarFile jar = new java.util.jar.JarFile(jarPath.toFile())) {
            var entries = jar.entries();
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement();
                if (!entry.getName().endsWith(".class")) continue;
                String internalName = entry.getName().substring(0, entry.getName().length() - 6);
                modOwnClasses.add(internalName);
                try (var in = jar.getInputStream(entry)) {
                    // bounded read against falsified-size entries
                    classBytesByName.put(internalName,
                            com.retromod.util.ZipSecurity.safeReadAllBytes(in));
                }
            }
        }

        com.retromod.core.verify.VerificationReport report =
                new com.retromod.core.verify.VerificationReport(
                        modId, TARGET_MC_VERSION, classBytesByName.size());

        // pattern-matching context shared across all class visits for this mod
        com.retromod.core.pattern.MatchContext matchCtx = null;
        if (RetromodTransformer.isPatternMatchingEnabled()) {
            com.retromod.core.verify.McSymbolIndex idx = transformer.getFuzzyResolver() != null
                    ? new com.retromod.core.verify.FuzzyBackedSymbolIndex(
                            transformer.getFuzzyResolver(), TARGET_MC_VERSION)
                    : com.retromod.core.pattern.MatchContext.empty().mcIndex();
            matchCtx = new com.retromod.core.pattern.MatchContext(
                    modOwnClasses,
                    com.retromod.core.verify.LoaderApiRenames.getInstance(),
                    idx);
        }

        int bridgeCountBefore = transformer.getBridgeSynthesizer().getBridgesSynthesized();

        // Second pass: transform each class, then optional post-processing. Runs in parallel
        // (-Dretromod.parallelism, default = all cores); each per-class pipeline is independent.
        final com.retromod.core.pattern.MatchContext finalMatchCtx = matchCtx;
        // The jar's own classes, as the transform paths give them, so a class it defines keeps its name here too.
        java.util.function.Function<String, byte[]> jarClasses = classBytesByName::get;
        com.retromod.core.parallel.RetromodExecutors.parallelForEachEntry(
                classBytesByName,
                (className, bytes) -> {
                    byte[] transformed;
                    try (var jar = transformer.pushJarClassBytesProvider(jarClasses)) {
                        transformed = transformer.transformClass(bytes, className);
                    }
                    transformed = transformer.synthesizeBridges(transformed, modOwnClasses);
                    transformer.verifyClass(transformed, className, modOwnClasses, report);
                    if (finalMatchCtx != null) {
                        for (var m : transformer.matchPatterns(transformed, finalMatchCtx)) {
                            report.addPatternMatch(m);
                        }
                    }
                });

        int bridgesThisMod = transformer.getBridgeSynthesizer().getBridgesSynthesized()
                           - bridgeCountBefore;
        report.setBridgesSynthesized(bridgesThisMod);

        System.out.println("  " + report.summaryLine());
        return report;
    }
}
