/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.oldshape.v26_1;

import java.lang.reflect.Method;
import net.minecraft.advancements.AdvancementNode;
import net.minecraft.advancements.DisplayInfo;
import net.minecraft.server.MinecraftServer;

/** 26.1 advancement layout calls on 26.4, where the tree position moved from the display to the tree node. */
public final class AdvancementCalls {

    private AdvancementCalls() {}

    /** {@code DisplayInfo.getX()}: the x of the live tree node showing this display, or 0 when no tree shows it. */
    public static float getX(DisplayInfo display) {
        AdvancementNode node = nodeOf(display);
        return node == null ? 0.0F : node.x();
    }

    /** {@code DisplayInfo.getY()}: the y of the live tree node showing this display, or 0 when no tree shows it. */
    public static float getY(DisplayInfo display) {
        AdvancementNode node = nodeOf(display);
        return node == null ? 0.0F : node.y();
    }

    // The client's tree first, since the old callers drew it; then the running server's.
    private static AdvancementNode nodeOf(DisplayInfo display) {
        AdvancementNode node = ClientAdvancementTree.find(display);
        if (node != null) return node;
        MinecraftServer server = ServerHooks.runningServer();
        return server == null ? null : find(server.getAdvancements().tree().nodes(), display);
    }

    /** The tree node whose advancement shows exactly this display. */
    static AdvancementNode find(Iterable<AdvancementNode> nodes, DisplayInfo display) {
        for (AdvancementNode node : nodes) {
            if (node.advancement().display().orElse(null) == display) return node;
        }
        return null;
    }

    // Each loader's way to the running server, looked up once by name, as LegacyRegistryContext does: the relink step
    // serves Forge and NeoForge mods too, and a jar for one loader must name no other loader's class.
    private static final class ServerHooks {
        static final Method FORGE_SERVER = method("net.minecraftforge.server.ServerLifecycleHooks", "getCurrentServer");
        static final Method NEOFORGE_SERVER = method("net.neoforged.neoforge.server.ServerLifecycleHooks", "getCurrentServer");
        static final Method FABRIC_LOADER = method("net.fabricmc.loader.api.FabricLoader", "getInstance");
        static final Method FABRIC_GAME = method("net.fabricmc.loader.api.FabricLoader", "getGameInstance");

        /** The running server through whichever hook this loader has, or null. */
        static MinecraftServer runningServer() {
            Object server = call(FORGE_SERVER, null);
            if (server == null) server = call(NEOFORGE_SERVER, null);
            // Fabric Loader's game instance is the server on a dedicated server.
            if (server == null) {
                Object fabric = call(FABRIC_LOADER, null);
                if (fabric != null) server = call(FABRIC_GAME, fabric);
            }
            return server instanceof MinecraftServer running ? running : null;
        }

        private static Method method(String owner, String name) {
            try {
                return Class.forName(owner, false, AdvancementCalls.class.getClassLoader()).getMethod(name);
            } catch (ReflectiveOperationException | LinkageError | RuntimeException notThisLoader) {
                return null;
            }
        }

        private static Object call(Method method, Object receiver) {
            if (method == null) return null;
            try {
                return method.invoke(receiver);
            } catch (ReflectiveOperationException | LinkageError | RuntimeException failed) {
                return null;
            }
        }
    }
}
