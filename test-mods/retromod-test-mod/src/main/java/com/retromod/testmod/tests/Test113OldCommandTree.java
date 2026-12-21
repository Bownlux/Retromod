/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.fabricmc.fabric.api.command.v2.ArgumentTypeRegistry;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.command.argument.serialize.ConstantArgumentSerializer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.util.Identifier;

import java.util.function.Predicate;

/** An old command tree that 26.4 refuses unless Retromod rebuilds its arguments, suggestions and requirements. */
public final class Test113OldCommandTree implements Test {

    // A requirement kept in a field that reads more than permissions, as Bookshelf and Balm keep theirs.
    private static final Predicate<ServerCommandSource> SERVER_ONLY =
            source -> source.hasPermissionLevel(2) && source.getServer() != null;

    private static volatile CommandDispatcher<ServerCommandSource> dispatcher;
    private static volatile int count;
    private static volatile String color;
    private static volatile boolean fieldRan;

    @Override
    public String description() {
        return "an old command tree with brigadier and custom arguments, suggestions and requirements registers";
    }

    @Override
    public TestResult run() {
        ArgumentTypeRegistry.registerArgumentType(new Identifier("retromod_testmod", "test113_color"), ColorArgument.class,
                ConstantArgumentSerializer.of(ColorArgument::new));
        CommandRegistrationCallback.EVENT.register((commands, registryAccess, environment) -> {
            // Kept for the server check: 26.4 no longer has Commands.getDispatcher().
            dispatcher = commands;
            commands.register(CommandManager.literal("retromodtest113")
                    .requires(source -> source.hasPermissionLevel(2))
                    .then(CommandManager.argument("count", IntegerArgumentType.integer(1, 64))
                            .suggests((context, builder) -> builder.suggest(8).buildFuture())
                            .executes(context -> count = IntegerArgumentType.getInteger(context, "count"))));
            commands.register(CommandManager.literal("retromodtest113color")
                    .then(CommandManager.argument("color", new ColorArgument())
                            .then(CommandManager.argument("note", StringArgumentType.greedyString())
                                    .executes(context -> {
                                        color = context.getArgument("color", String.class);
                                        return 1;
                                    }))));
            commands.register(CommandManager.literal("retromodtest113field").requires(SERVER_ONLY)
                    .executes(context -> {
                        fieldRan = true;
                        return 1;
                    }));
        });
        return TestResult.success();
    }

    /** Runs the commands as the server, which a 26.4 host only reaches when it accepted the tree. */
    public static Test checkOnServer(MinecraftServer server) {
        return new Test() {
            @Override
            public String description() {
                return "the old command tree runs on the server with its arguments parsed";
            }

            @Override
            public TestResult run() {
                if (dispatcher == null) return TestResult.fail("the command registration callback never ran");
                try {
                    dispatcher.execute("retromodtest113 7", server.getCommandSource());
                    dispatcher.execute("retromodtest113color red some note", server.getCommandSource());
                    dispatcher.execute("retromodtest113field", server.getCommandSource());
                } catch (Throwable e) {
                    // A missing member is an Error, and it is this case's failure as much as a parse error is.
                    return TestResult.fail("a command failed: " + e);
                }
                if (count != 7) return TestResult.fail("the count argument parsed as " + count);
                if (!fieldRan) return TestResult.fail("the command behind the field requirement did not run");
                return "color:red".equals(color) ? TestResult.success() : TestResult.fail("the color argument parsed as " + color);
            }
        };
    }

    /** A custom argument type with no settings, as small mods registered them. */
    public static final class ColorArgument implements ArgumentType<String> {
        @Override
        public String parse(StringReader reader) {
            return "color:" + reader.readUnquotedString();
        }
    }
}
