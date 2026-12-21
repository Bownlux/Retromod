/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.inplace;

import com.retromod.core.RetromodVersion;
import com.retromod.embedder.ModVersionInfo;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.jar.JarFile;

/** Finds a Forge-family jar pinned below its host on the host's own release, such as {@code [26.4]} on 26.4.1. */
public final class OlderPatchPin {

    private OlderPatchPin() {}

    /**
     * True when the loader refuses {@code jar} for a Minecraft pin below {@code host} that
     * {@link ModVersionInfo#needsTransformation} reads as current. {@code hostToml} is the
     * toml the host loader reads. An unreadable jar gives "no".
     */
    public static boolean refusedOnHost(Path jar, ModVersionInfo info, String host,
            String hostToml) {
        try (JarFile file = new JarFile(jar.toFile(), false)) {
            return refusedOnHost(ForgeModMetadata.read(file, hostToml), info, host);
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    static boolean refusedOnHost(Optional<ForgeModMetadata> hostTomlFacts, ModVersionInfo info,
            String host) {
        if (info == null || host == null || hostTomlFacts.isEmpty()) return false;
        // needsTransformation compares a version like 26.4 with the host's release only. When
        // the loader runs the older patch as its own (NeoForge 1.21.1 takes 1.21 mods), the
        // detector already reads the jar as the host, so it never gets here.
        if (!isReleaseOf(info.targetMcVersion(), host)) return false;
        for (ForgeModMetadata.Dependency dependency : hostTomlFacts.get().dependencies()) {
            if (!"minecraft".equals(dependency.modId())) continue;
            if (dependency.requirement() == ForgeModMetadata.Requirement.INCOMPATIBLE
                    || dependency.requirement() == ForgeModMetadata.Requirement.DISCOURAGED) {
                continue;
            }
            if (MavenVersionRange.certainlyBelow(dependency.versionRange(), host)) return true;
        }
        return false;
    }

    /** The toml a NeoForge host reads: {@code neoforge.mods.toml} from 1.20.5, {@code mods.toml} before. */
    public static String neoForgeHostToml(String host) {
        return RetromodVersion.mcVersionExceeds("1.20.5", host)
                ? ForgeModMetadata.FORGE_TOML : ForgeModMetadata.NEOFORGE_TOML;
    }

    /** True for a two-part release such as 26.4 when the host is one of its patches, such as 26.4.1. */
    private static boolean isReleaseOf(String release, String host) {
        return release != null && release.matches("\\d{1,9}\\.\\d{1,9}")
                && host.startsWith(release + ".");
    }
}
