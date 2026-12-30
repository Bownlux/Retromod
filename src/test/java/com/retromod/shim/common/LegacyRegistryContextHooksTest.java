/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** The rebuilt registry context finds each loader's server hook once, and still reads the running server on every call. */
class LegacyRegistryContextHooksTest {

    private static final Path COMPILED = Path.of("target", "legacyapi-classes");
    private static final String CONTEXT = "com/retromod/legacyapi/minecraft/core/LegacyRegistryContext";
    private static final String FORGE_HOOKS = "net.minecraftforge.server.ServerLifecycleHooks";
    private static final String NEOFORGE_HOOKS = "net.neoforged.neoforge.server.ServerLifecycleHooks";

    /** Stand-ins for the host types the context calls, with a server that hands out a named registry access. */
    private static final Map<String, String> HOST = Map.of(
            "net/minecraft/core/HolderLookup.java", "package net.minecraft.core; public interface HolderLookup<T> { interface Provider {} }",
            "net/minecraft/core/RegistryAccess.java", "package net.minecraft.core;"
                    + " public interface RegistryAccess extends HolderLookup.Provider { interface Frozen extends RegistryAccess {} }",
            "net/minecraft/core/StandInAccess.java", "package net.minecraft.core;"
                    + " public record StandInAccess(String name) implements RegistryAccess.Frozen {}",
            "net/minecraft/server/MinecraftServer.java", "package net.minecraft.server; import net.minecraft.core.RegistryAccess;"
                    + " public class MinecraftServer { private final RegistryAccess.Frozen access;"
                    + " public MinecraftServer(RegistryAccess.Frozen access) { this.access = access; }"
                    + " public RegistryAccess.Frozen registryAccess() { return access; } }");

    private static final Map<String, String> NEOFORGE = Map.of(
            "net/neoforged/neoforge/server/ServerLifecycleHooks.java", "package net.neoforged.neoforge.server;"
                    + " public final class ServerLifecycleHooks { public static net.minecraft.server.MinecraftServer current;"
                    + " public static net.minecraft.server.MinecraftServer getCurrentServer() { return current; } }");

    @Test
    @DisplayName("with no save running and no loader hook, each hook name is looked up once, not on every call")
    void looksEachHookUpOnce(@TempDir Path dir) throws Throwable {
        Game game = new Game(dir, HOST);

        for (int call = 0; call < 3; call++) assertNull(game.available(), "no save, no server and no client world");

        assertEquals(1, game.lookups(FORGE_HOOKS), "Forge's hook was looked up again");
        assertEquals(1, game.lookups(NEOFORGE_HOOKS), "NeoForge's hook was looked up again");
    }

    @Test
    @DisplayName("the found hook still answers with whichever server runs now, so a new world's registries are used")
    void readsTheCurrentServerEachCall(@TempDir Path dir) throws Throwable {
        Map<String, String> sources = new HashMap<>(HOST);
        sources.putAll(NEOFORGE);
        Game game = new Game(dir, sources);

        assertNull(game.available(), "no server runs yet");
        game.runServer("first");
        assertEquals("first", game.accessName(game.available()));
        game.runServer("second");
        assertEquals("second", game.accessName(game.available()), "the server is read on each call; only the hook is kept");
        assertEquals(1, game.lookups(FORGE_HOOKS));
    }

    /** The stand-in host and the compiled context in a class loader of their own, which counts each class lookup. */
    private static final class Game {
        private final Map<String, AtomicInteger> lookups = new ConcurrentHashMap<>();
        private final ClassLoader loader;

        Game(Path dir, Map<String, String> sources) throws Exception {
            Map<String, byte[]> classes = new HashMap<>(BridgeHarness.compile(dir, sources));
            for (String name : new String[] {CONTEXT, CONTEXT + "$ServerHooks", CONTEXT + "$ClientRegistries",
                    "com/retromod/legacyapi/forge/LegacySharedSlots"}) {
                classes.put(name, Files.readAllBytes(COMPILED.resolve(name + ".class")));
            }
            loader = new ClassLoader(ClassLoader.getPlatformClassLoader()) {
                @Override
                protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                    lookups.computeIfAbsent(name, unused -> new AtomicInteger()).incrementAndGet();
                    return super.loadClass(name, resolve);
                }

                @Override
                protected Class<?> findClass(String name) throws ClassNotFoundException {
                    byte[] bytes = classes.get(name.replace('.', '/'));
                    if (bytes == null) throw new ClassNotFoundException(name);
                    return defineClass(name, bytes, 0, bytes.length);
                }
            };
        }

        int lookups(String name) {
            AtomicInteger count = lookups.get(name);
            return count == null ? 0 : count.get();
        }

        Object available() throws Throwable {
            try {
                return Class.forName(CONTEXT.replace('/', '.'), true, loader).getMethod("available").invoke(null);
            } catch (InvocationTargetException failure) {
                throw failure.getCause();
            }
        }

        void runServer(String accessName) throws Exception {
            Object access = Class.forName("net.minecraft.core.StandInAccess", true, loader).getConstructor(String.class)
                    .newInstance(accessName);
            Class<?> frozen = Class.forName("net.minecraft.core.RegistryAccess$Frozen", true, loader);
            Object server = Class.forName("net.minecraft.server.MinecraftServer", true, loader).getConstructor(frozen)
                    .newInstance(access);
            Class.forName(NEOFORGE_HOOKS, true, loader).getField("current").set(null, server);
        }

        String accessName(Object access) throws Exception {
            assertNotNull(access, "the running server's registries");
            return (String) access.getClass().getMethod("name").invoke(access);
        }
    }
}
