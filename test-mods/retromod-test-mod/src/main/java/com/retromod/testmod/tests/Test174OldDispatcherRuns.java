/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;

/** Parses and runs a command through the server's own dispatcher, which 26.4 keeps only inside its parse box. */
public final class Test174OldDispatcherRuns implements Test {

    private static volatile int value;

    @Override
    public String description() {
        return "a command for the old dispatcher registers";
    }

    @Override
    public TestResult run() {
        CommandRegistrationCallback.EVENT.register((commands, registryAccess, environment) ->
                commands.register(CommandManager.literal("retromodtest174")
                        .then(CommandManager.argument("value", IntegerArgumentType.integer(0, 99))
                                .executes(context -> value = IntegerArgumentType.getInteger(context, "value")))));
        return TestResult.success();
    }

    /** Runs the command through the server's dispatcher, by text and from a parse, as old mods did. */
    public static Test checkOnServer(MinecraftServer server) {
        return new Test() {
            @Override
            public String description() {
                return "the server's dispatcher parses and runs an old command as the server";
            }

            @Override
            public TestResult run() {
                try {
                    CommandDispatcher<ServerCommandSource> dispatcher = server.getCommandManager().getDispatcher();
                    dispatcher.execute("retromodtest174 5", server.getCommandSource());
                    if (value != 5) return TestResult.fail("running by text set " + value);
                    ParseResults<ServerCommandSource> parse = dispatcher.parse("retromodtest174 9", server.getCommandSource());
                    dispatcher.execute(parse);
                    return value == 9 ? TestResult.success() : TestResult.fail("running a parse set " + value);
                } catch (Throwable e) {
                    // A missing member is an Error, and it is this case's failure as much as a parse error is.
                    return TestResult.fail("the command failed: " + e);
                }
            }
        };
    }
}
