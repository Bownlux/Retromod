/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.module.InvalidModuleDescriptorException;
import java.lang.module.ModuleDescriptor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** Repairs the module descriptors a strict module loader refuses: a root module-info.class and service files. */
public final class ModuleInfoRepair {

    private static final Logger LOGGER = LoggerFactory.getLogger("Retromod");
    private static final String MODULE_INFO = "module-info.class";
    private static final String SERVICES = "META-INF/services/";
    // Forge and NeoForge load a jar with this metadata as a module, which checks its service providers.
    private static final List<String> MODULE_METADATA = List.of("META-INF/mods.toml", "META-INF/neoforge.mods.toml");

    private ModuleInfoRepair() {}

    /** Checks an extracted jar; returns true when its module-info was removed. */
    public static boolean dropInvalid(Path modDir, String jarName) throws IOException {
        Path moduleInfo = modDir.resolve(MODULE_INFO);
        boolean hasModuleInfo = Files.isRegularFile(moduleInfo);
        boolean loadsAsModule = MODULE_METADATA.stream().anyMatch(name -> Files.isRegularFile(modDir.resolve(name)));
        if (!hasModuleInfo && !loadsAsModule) return false;
        Set<String> packages = new HashSet<>();
        try (Stream<Path> files = Files.walk(modDir)) {
            files.filter(Files::isRegularFile)
                    .map(file -> modDir.relativize(file).toString().replace('\\', '/'))
                    .forEach(name -> addPackage(packages, name));
        }
        boolean dropped = false;
        if (hasModuleInfo) {
            String problem = problem(Files.readAllBytes(moduleInfo), packages);
            if (problem != null) {
                Files.delete(moduleInfo);
                report(jarName, problem);
                dropped = true;
            }
        }
        // Without its own descriptor the jar is an automatic module, whose providers come from its service files.
        if (loadsAsModule && (!hasModuleInfo || dropped)) {
            Path services = modDir.resolve(SERVICES);
            if (Files.isDirectory(services)) {
                try (Stream<Path> files = Files.list(services)) {
                    for (Path file : files.filter(Files::isRegularFile).toList()) {
                        // Decoded leniently, as the loader and the jar path read it, so a stray byte cannot fail the translation.
                        String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
                        String kept = keptProviders(text, packages, jarName, file.getFileName().toString());
                        if (kept == null) continue;
                        if (kept.isEmpty()) Files.delete(file);
                        else Files.writeString(file, kept);
                    }
                }
            }
        }
        return dropped;
    }

    /** Checks a jar on disk and rewrites it without an invalid module-info or service providers it lacks. */
    public static boolean dropInvalid(Path jar) throws IOException {
        String problem = null;
        Map<String, String> repairedServices = new HashMap<>();
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            ZipEntry moduleInfo = zip.getEntry(MODULE_INFO);
            boolean loadsAsModule = MODULE_METADATA.stream().anyMatch(name -> zip.getEntry(name) != null);
            if (moduleInfo == null && !loadsAsModule) return false;
            Set<String> packages = new HashSet<>();
            for (Enumeration<? extends ZipEntry> entries = zip.entries(); entries.hasMoreElements(); ) {
                addPackage(packages, entries.nextElement().getName());
            }
            if (moduleInfo != null) {
                try (InputStream in = zip.getInputStream(moduleInfo)) {
                    problem = problem(in.readAllBytes(), packages);
                }
            }
            // Without its own descriptor the jar is an automatic module, whose providers come from its service files.
            if (loadsAsModule && (moduleInfo == null || problem != null)) {
                for (Enumeration<? extends ZipEntry> entries = zip.entries(); entries.hasMoreElements(); ) {
                    ZipEntry entry = entries.nextElement();
                    if (entry.isDirectory() || !entry.getName().startsWith(SERVICES)
                            || entry.getName().indexOf('/', SERVICES.length()) >= 0) {
                        continue;
                    }
                    String text;
                    try (InputStream in = zip.getInputStream(entry)) {
                        text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                    }
                    String kept = keptProviders(text, packages, jar.getFileName().toString(),
                            entry.getName().substring(SERVICES.length()));
                    if (kept != null) repairedServices.put(entry.getName(), kept);
                }
            }
            if (problem == null && repairedServices.isEmpty()) return false;
            // Copy every other entry as it is, then put the copy in place of the jar.
            Path copy = Files.createTempFile(jar.toAbsolutePath().getParent(), "." + jar.getFileName(), ".tmp");
            try (OutputStream out = Files.newOutputStream(copy); ZipOutputStream zipOut = new ZipOutputStream(out)) {
                for (Enumeration<? extends ZipEntry> entries = zip.entries(); entries.hasMoreElements(); ) {
                    ZipEntry entry = entries.nextElement();
                    if (problem != null && entry.getName().equals(MODULE_INFO)) continue;
                    String repaired = repairedServices.get(entry.getName());
                    if (repaired != null && repaired.isEmpty()) continue;
                    zipOut.putNextEntry(new ZipEntry(entry.getName()));
                    if (repaired != null) {
                        zipOut.write(repaired.getBytes(StandardCharsets.UTF_8));
                    } else if (!entry.isDirectory()) {
                        try (InputStream in = zip.getInputStream(entry)) {
                            in.transferTo(zipOut);
                        }
                    }
                    zipOut.closeEntry();
                }
            } catch (IOException | RuntimeException e) {
                Files.deleteIfExists(copy);
                throw e;
            }
            Files.move(copy, jar, StandardCopyOption.REPLACE_EXISTING);
        }
        if (problem != null) report(jar.getFileName().toString(), problem);
        return problem != null;
    }

    /** The service file without providers whose package the jar lacks; empty when none is left, null when all stay. */
    static String keptProviders(String serviceFile, Set<String> packages, String jarName, String service) {
        // A module layer refuses such a provider with InvalidModuleDescriptorException.
        StringBuilder kept = new StringBuilder();
        boolean droppedAny = false;
        boolean keptAny = false;
        for (String line : serviceFile.split("\\R")) {
            String provider = line.contains("#") ? line.substring(0, line.indexOf('#')).trim() : line.trim();
            if (!provider.isEmpty()) {
                int dot = provider.lastIndexOf('.');
                if (dot <= 0 || !packages.contains(provider.substring(0, dot))) {
                    droppedAny = true;
                    LOGGER.warn("Removed the service provider {} for {} from {}: the jar does not contain it, and "
                            + "Forge and NeoForge refuse a jar whose service file names a missing class.",
                            provider, service, jarName);
                    continue;
                }
                keptAny = true;
            }
            kept.append(line).append('\n');
        }
        if (!droppedAny) return null;
        return keptAny ? kept.toString() : "";
    }

    /** The JDK's objection to this descriptor against the jar's packages, or null when it is valid. */
    static String problem(byte[] moduleInfo, Set<String> packages) {
        try {
            ModuleDescriptor.read(new ByteArrayInputStream(moduleInfo), () -> packages);
            return null;
        } catch (InvalidModuleDescriptorException invalid) {
            return invalid.getMessage();
        } catch (IOException unreadable) {
            return "unreadable descriptor: " + unreadable.getMessage();
        }
    }

    // A class outside META-INF names its package; multi-release copies under META-INF/versions do not
    // count, because the root descriptor must stand on the root classes.
    private static void addPackage(Set<String> packages, String entryName) {
        if (!entryName.endsWith(".class") || entryName.startsWith("META-INF/")) return;
        int slash = entryName.lastIndexOf('/');
        if (slash > 0) packages.add(entryName.substring(0, slash).replace('/', '.'));
    }

    private static void report(String jarName, String problem) {
        // A shaded library's descriptor left at the root, as in JEI, is the usual cause.
        LOGGER.warn("Removed the module descriptor from {}: {}. Forge refuses a jar whose descriptor "
                + "names a package the jar does not contain, so it now loads as an automatic module.",
                jarName, problem);
    }
}
