/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.JarFile;

/** Keeps Forge's entry annotations in a jar that is also a NeoForge mod, so NeoForge never runs its Forge branch. */
public final class ForgeBranchGuard {

    // The names that make NeoForge construct a class or subscribe it to an event bus once they are redirected.
    private static final Set<String> FORGE_ENTRY_NAMES = Set.of(
            "net/minecraftforge/fml/common/Mod",
            "net/minecraftforge/fml/common/Mod$EventBusSubscriber",
            "net/minecraftforge/fml/common/Mod$EventBusSubscriber$Bus");
    private static final int MAX_REMEMBERED_JARS = 512;
    private static final Map<JarStamp, Boolean> NEOFORGE_MOD_JARS = new ConcurrentHashMap<>();

    private ForgeBranchGuard() {}

    /** Whether the mod from {@code modJar} keeps {@code name} instead of taking its class redirect. */
    public static boolean keepsForgeName(String name, Path modJar) {
        if (modJar == null || !FORGE_ENTRY_NAMES.contains(name)) return false;
        // A jar built for Forge and NeoForge, such as Collective, has an entry class for each loader under the same
        // mod id. The redirect would make the Forge one a second NeoForge entry point, which then fails on Forge's API.
        JarStamp stamp = JarStamp.of(modJar);
        if (stamp == null) return false;
        if (NEOFORGE_MOD_JARS.size() > MAX_REMEMBERED_JARS) NEOFORGE_MOD_JARS.clear();
        return NEOFORGE_MOD_JARS.computeIfAbsent(stamp, ForgeBranchGuard::carriesNeoForgeMod);
    }

    private static boolean carriesNeoForgeMod(JarStamp stamp) {
        try (JarFile jar = new JarFile(stamp.path().toFile(), false)) {
            return ForgeTomlChoice.carriesNeoForgeMod(jar);
        } catch (IOException | RuntimeException unreadable) {
            // A jar that cannot be read takes the redirect, as every Forge mod on NeoForge does.
            return false;
        }
    }

    /** A jar by path, size and modification time, so a file rewritten under the same name is read again. */
    private record JarStamp(Path path, long size, long modified) {
        static JarStamp of(Path jar) {
            try {
                Path absolute = jar.toAbsolutePath().normalize();
                return new JarStamp(absolute, Files.size(absolute), Files.getLastModifiedTime(absolute).toMillis());
            } catch (IOException | RuntimeException unreadable) {
                return null;
            }
        }
    }
}
