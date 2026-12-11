/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.SimpleTest;
import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.fabricmc.fabric.api.event.server.ServerStartCallback;
import net.fabricmc.fabric.api.event.server.ServerTickCallback;
import net.fabricmc.fabric.api.registry.CommandRegistry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.command.CommandManager;

/** The commands v0 registry and the events lifecycle v0 server callbacks, registered at init and checked once the server runs. */
public final class Test150OldCommandsAndLifecycleV0 implements Test {

    // Kept from common init for the server-started half.
    private static MinecraftServer started;

    @Override
    public String description() {
        return "commands v0, ServerStartCallback and ServerTickCallback register while the mod initializes";
    }

    @Override
    public TestResult run() {
        try {
            CommandRegistry.INSTANCE.register(false, dispatcher -> dispatcher.register(
                    CommandManager.literal("retromod_v0_command").executes(context -> 1)));
            ServerStartCallback.EVENT.register(server -> started = server);
            ServerTickCallback.EVENT.register(server -> { });
        } catch (RuntimeException | LinkageError e) {
            return TestResult.fail("registering threw " + e);
        }
        return TestResult.success();
    }

    /** The server-started half: the start callback saw this server and the command is in its tree. */
    public static Test checkOnServer(MinecraftServer server) {
        return new SimpleTest("the commands v0 command and the v0 start callback reached the running server", () -> {
            if (started != server) return TestResult.fail("ServerStartCallback saw " + started);
            if (server.getCommandManager().getDispatcher().getRoot().getChild("retromod_v0_command") == null) {
                return TestResult.fail("the server has no retromod_v0_command");
            }
            return TestResult.success();
        });
    }
}
