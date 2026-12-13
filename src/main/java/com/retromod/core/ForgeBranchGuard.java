/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import com.retromod.util.McReflect;
import org.objectweb.asm.ClassReader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.JarFile;

/** Keeps the Forge branch of a jar that is also a NeoForge mod on its Forge names, so NeoForge never runs it. */
public final class ForgeBranchGuard {

    // The names that make NeoForge construct a class or subscribe it to an event bus once they are redirected.
    private static final Set<String> FORGE_ENTRY_NAMES = Set.of(
            "net/minecraftforge/fml/common/Mod",
            "net/minecraftforge/fml/common/Mod$EventBusSubscriber",
            "net/minecraftforge/fml/common/Mod$EventBusSubscriber$Bus");
    private static final String FORGE_ROOT = "net/minecraftforge/";
    private static final int MAX_REMEMBERED_JARS = 512;
    private static final Map<JarStamp, Boolean> NEOFORGE_MOD_JARS = new ConcurrentHashMap<>();
    private static final Map<BranchKey, Set<String>> FORGE_BRANCHES = new ConcurrentHashMap<>();
    // Whether the class this thread is translating belongs to its jar's Forge branch.
    private static final ThreadLocal<Boolean> IN_FORGE_BRANCH = new ThreadLocal<>();

    private ForgeBranchGuard() {}

    /** Whether the mod from {@code modJar} keeps {@code name} instead of taking its class redirect. */
    public static boolean keepsForgeName(String name, Path modJar) {
        if (modJar == null || name == null) return false;
        // The Forge branch keeps every Forge name, so its Forge calls stay as inert as they were on the jar's own host.
        if (name.startsWith(FORGE_ROOT) && Boolean.TRUE.equals(IN_FORGE_BRANCH.get())) return true;
        if (!FORGE_ENTRY_NAMES.contains(name)) return false;
        // A jar built for Forge and NeoForge, such as Collective, has an entry class for each loader under the same
        // mod id. The redirect would make the Forge one a second NeoForge entry point, which then fails on Forge's API.
        JarStamp stamp = JarStamp.of(modJar);
        if (stamp == null) return false;
        if (NEOFORGE_MOD_JARS.size() > MAX_REMEMBERED_JARS) NEOFORGE_MOD_JARS.clear();
        return NEOFORGE_MOD_JARS.computeIfAbsent(stamp, ForgeBranchGuard::carriesNeoForgeMod);
    }

    /** A class's translation scope, which marks it as Forge branch code until it closes. */
    public interface ClassScope extends AutoCloseable {
        @Override
        void close();
    }

    private static final ClassScope NO_SCOPE = () -> {};

    /** Opens the scope for translating {@code classBytes} from {@code modJar}, a branch scope for a Forge branch class. */
    public static ClassScope enterClass(byte[] classBytes, Path modJar, String modMcVersion) {
        if (classBytes == null) return NO_SCOPE;
        // A class NeoForge never reaches that names Forge keeps its Forge names inside the scope.
        Set<String> branch = branchFor(modJar, modMcVersion);
        if (branch.isEmpty() || !branch.contains(classNameOf(classBytes))) return NO_SCOPE;
        return enterBranch();
    }

    /** The Forge branch of the mod from {@code modJar} when it is translated for a NeoForge host, or an empty set. */
    public static Set<String> branchFor(Path modJar, String modMcVersion) {
        if (modJar == null) return Set.of();
        JarStamp stamp = JarStamp.of(modJar);
        if (stamp == null) return Set.of();
        if (FORGE_BRANCHES.size() > MAX_REMEMBERED_JARS) FORGE_BRANCHES.clear();
        // The key holds everything the answer depends on, so the host's loader is looked up once per jar, not per class.
        BranchKey key = new BranchKey(stamp, RetromodVersion.TARGET_MC_VERSION, modMcVersion, McReflect.isForceNeoForge());
        return FORGE_BRANCHES.computeIfAbsent(key, ForgeBranchGuard::readForgeBranch);
    }

    /** Opens a Forge branch scope for a pass that renames a branch class after the class pass, such as the embed. */
    public static ClassScope enterBranch() {
        Boolean previous = IN_FORGE_BRANCH.get();
        IN_FORGE_BRANCH.set(Boolean.TRUE);
        return () -> {
            if (previous == null) IN_FORGE_BRANCH.remove();
            else IN_FORGE_BRANCH.set(previous);
        };
    }

    // The Forge branch as NeoForgeReach finds it, read once per jar and translation target.
    private static Set<String> readForgeBranch(BranchKey key) {
        // Only a NeoForge host runs the jar's NeoForge side, so on any other host no class is a Forge branch.
        if (!McReflect.isNeoForge()) return Set.of();
        boolean manifestConfigsLoad = NeoForgeReach.manifestConfigsLoad(key.targetMcVersion(), key.modMcVersion());
        try (JarFile jar = new JarFile(key.stamp().path().toFile(), false)) {
            return NeoForgeReach.forgeBranch(jar, manifestConfigsLoad);
        } catch (IOException | RuntimeException unreadable) {
            // A jar that cannot be read has no Forge branch, so every class takes the usual redirects.
            return Set.of();
        }
    }

    private static String classNameOf(byte[] classBytes) {
        try {
            return new ClassReader(classBytes).getClassName();
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    private static boolean carriesNeoForgeMod(JarStamp stamp) {
        try (JarFile jar = new JarFile(stamp.path().toFile(), false)) {
            return ForgeTomlChoice.carriesNeoForgeMod(jar);
        } catch (IOException | RuntimeException unreadable) {
            // A jar that cannot be read takes the redirect, as every Forge mod on NeoForge does.
            return false;
        }
    }

    /** One jar's Forge branch question: the jar, the host and mod versions, and whether a NeoForge target is forced. */
    private record BranchKey(JarStamp stamp, String targetMcVersion, String modMcVersion, boolean forcedNeoForge) {}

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
