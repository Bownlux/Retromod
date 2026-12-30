/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** The rebuilt 26.1 {@code DisplayInfo.getX/getY} read the server's advancement tree on a dedicated server of every loader. */
class OldShapeAdvancementCallsTest {

    private static final Path COMPILED = Path.of("target", "legacyapi-classes");
    private static final String PACKAGE = "com/retromod/legacyapi/minecraft/oldshape/v26_1/";
    private static final String CALLS = PACKAGE + "AdvancementCalls";

    /** Stand-ins for the 26.4 host types the calls read, with no client classes, as on a dedicated server. */
    private static final Map<String, String> HOST = Map.of(
            "net/minecraft/advancements/DisplayInfo.java", "package net.minecraft.advancements; public final class DisplayInfo {}",
            "net/minecraft/advancements/Advancement.java", "package net.minecraft.advancements; public final class Advancement {"
                    + " private final java.util.Optional<DisplayInfo> display;"
                    + " public Advancement(DisplayInfo display) { this.display = java.util.Optional.ofNullable(display); }"
                    + " public java.util.Optional<DisplayInfo> display() { return display; } }",
            "net/minecraft/advancements/AdvancementNode.java", "package net.minecraft.advancements; public class AdvancementNode {"
                    + " private final Advancement advancement; private final float x, y;"
                    + " public AdvancementNode(Advancement advancement, float x, float y) { this.advancement = advancement; this.x = x; this.y = y; }"
                    + " public Advancement advancement() { return advancement; } public float x() { return x; } public float y() { return y; } }",
            "net/minecraft/advancements/AdvancementTree.java", "package net.minecraft.advancements; public class AdvancementTree {"
                    + " public final java.util.List<AdvancementNode> list = new java.util.ArrayList<>();"
                    + " public java.util.Collection<AdvancementNode> nodes() { return list; } }",
            "net/minecraft/server/ServerAdvancementManager.java", "package net.minecraft.server; public class ServerAdvancementManager {"
                    + " public final net.minecraft.advancements.AdvancementTree tree = new net.minecraft.advancements.AdvancementTree();"
                    + " public net.minecraft.advancements.AdvancementTree tree() { return tree; } }",
            "net/minecraft/server/MinecraftServer.java", "package net.minecraft.server; public class MinecraftServer {"
                    + " public final ServerAdvancementManager advancements = new ServerAdvancementManager();"
                    + " public ServerAdvancementManager getAdvancements() { return advancements; } }");

    /** Each loader's hook to the running server, with a static slot the test fills. */
    private static final Map<String, Map<String, String>> HOOKS = Map.of(
            "forge", Map.of("net/minecraftforge/server/ServerLifecycleHooks.java", "package net.minecraftforge.server;"
                    + " public final class ServerLifecycleHooks { public static Object current;"
                    + " public static net.minecraft.server.MinecraftServer getCurrentServer() { return (net.minecraft.server.MinecraftServer) current; } }"),
            "neoforge", Map.of("net/neoforged/neoforge/server/ServerLifecycleHooks.java", "package net.neoforged.neoforge.server;"
                    + " public final class ServerLifecycleHooks { public static Object current;"
                    + " public static net.minecraft.server.MinecraftServer getCurrentServer() { return (net.minecraft.server.MinecraftServer) current; } }"),
            "fabric", Map.of("net/fabricmc/loader/api/FabricLoader.java", "package net.fabricmc.loader.api;"
                    + " public final class FabricLoader { public static Object current; private static final FabricLoader INSTANCE = new FabricLoader();"
                    + " public static FabricLoader getInstance() { return INSTANCE; } public Object getGameInstance() { return current; } }"));

    private static final Map<String, String> SLOT = Map.of(
            "forge", "net.minecraftforge.server.ServerLifecycleHooks",
            "neoforge", "net.neoforged.neoforge.server.ServerLifecycleHooks",
            "fabric", "net.fabricmc.loader.api.FabricLoader");

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"forge", "neoforge", "fabric"})
    @DisplayName("on a dedicated server, the position comes from the running server's tree node, and 0 for a display in no tree")
    void readsTheServerTree(String loader, @TempDir Path dir) throws Throwable {
        Server server = new Server(dir, loader);
        Object shown = server.addNode(3.5F, -2.0F);
        Object hidden = server.newDisplay();

        assertEquals(3.5F, server.call("getX", shown), "x of the node showing the display");
        assertEquals(-2.0F, server.call("getY", shown), "y of the node showing the display");
        assertEquals(0.0F, server.call("getX", hidden), "a display in no tree reads 0, as the row states");
    }

    /** The stand-in host, one loader's hook, and the compiled calls in a class loader of their own, with a running server. */
    private static final class Server {
        private final ClassLoader loader;
        private final Object server;

        Server(Path dir, String loaderName) throws Exception {
            Map<String, String> sources = new HashMap<>(HOST);
            sources.putAll(HOOKS.get(loaderName));
            Map<String, byte[]> classes = new HashMap<>(BridgeHarness.compile(dir, sources));
            // The calls with their nested classes, and the client tree reader, as Retromod copies them into a mod.
            Path folder = COMPILED.resolve(CALLS).getParent();
            try (var files = Files.list(folder)) {
                for (Path file : files.toList()) {
                    String simple = file.getFileName().toString();
                    if (!simple.startsWith("AdvancementCalls") && !simple.startsWith("ClientAdvancementTree")) continue;
                    classes.put(PACKAGE + simple.replace(".class", ""), Files.readAllBytes(file));
                }
            }
            loader = new ClassLoader(ClassLoader.getPlatformClassLoader()) {
                @Override
                protected Class<?> findClass(String name) throws ClassNotFoundException {
                    byte[] bytes = classes.get(name.replace('.', '/'));
                    if (bytes == null) throw new ClassNotFoundException(name);
                    return defineClass(name, bytes, 0, bytes.length);
                }
            };
            server = type("net.minecraft.server.MinecraftServer").getConstructor().newInstance();
            type(SLOT.get(loaderName)).getField("current").set(null, server);
        }

        Object newDisplay() throws Exception {
            return type("net.minecraft.advancements.DisplayInfo").getConstructor().newInstance();
        }

        /** Adds a node at (x, y) for a new display to the server's tree and returns that display. */
        Object addNode(float x, float y) throws Exception {
            Object display = newDisplay();
            Class<?> displayType = type("net.minecraft.advancements.DisplayInfo");
            Class<?> advancementType = type("net.minecraft.advancements.Advancement");
            Object advancement = advancementType.getConstructor(displayType).newInstance(display);
            Object node = type("net.minecraft.advancements.AdvancementNode")
                    .getConstructor(advancementType, float.class, float.class).newInstance(advancement, x, y);
            Object manager = server.getClass().getMethod("getAdvancements").invoke(server);
            Object tree = manager.getClass().getMethod("tree").invoke(manager);
            @SuppressWarnings("unchecked")
            java.util.List<Object> nodes = (java.util.List<Object>) tree.getClass().getField("list").get(tree);
            nodes.add(node);
            return display;
        }

        Object call(String method, Object display) throws Throwable {
            try {
                return type(CALLS.replace('/', '.')).getMethod(method, type("net.minecraft.advancements.DisplayInfo")).invoke(null, display);
            } catch (InvocationTargetException failure) {
                throw failure.getCause();
            }
        }

        private Class<?> type(String name) throws ClassNotFoundException {
            return Class.forName(name, true, loader);
        }
    }
}
