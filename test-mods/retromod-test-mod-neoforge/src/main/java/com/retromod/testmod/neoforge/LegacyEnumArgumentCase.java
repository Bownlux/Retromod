/*
 * Retromod Test Mod (NeoForge)
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.neoforge;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.Direction;
import net.neoforged.neoforge.server.command.EnumArgument;

import java.lang.reflect.Proxy;
import java.util.List;

/** NeoForge's enum command argument, which 26.4 removed and Retromod rebuilds; Falling Leaves uses it for a client command. */
final class LegacyEnumArgumentCase {

    private LegacyEnumArgumentCase() {}

    /** Parses a constant by its exact name, rejects another spelling, and lists every constant as an example. */
    static boolean parsesConstants() throws CommandSyntaxException {
        EnumArgument<Direction> argument = EnumArgument.enumArgument(Direction.class);
        if (argument.parse(new StringReader("NORTH")) != Direction.NORTH) return false;
        try {
            argument.parse(new StringReader("sideways"));
            return false;
        } catch (CommandSyntaxException expected) {
            // An unknown name is a syntax error, as it was on 26.3.
        }
        return argument.getExamples().size() == Direction.values().length;
    }

    /** On 26.4 a command with it reaches every client as Minecraft's word argument and lists the constants there. */
    @SuppressWarnings({"rawtypes", "unchecked"})
    static boolean reachesClientsAsAWord() throws ReflectiveOperationException {
        RequiredArgumentBuilder<CommandSourceStack, Direction> node =
                Commands.argument("direction", EnumArgument.enumArgument(Direction.class));
        Class<?> wrapper;
        try {
            wrapper = Class.forName("net.minecraft.commands.arguments.SerializableArgument$BrigadierWrapper");
        } catch (ClassNotFoundException olderHost) {
            // Before 26.4 NeoForge sends its own enum argument type, so there is nothing more to check.
            return true;
        }
        Object network = wrapper.getMethod("argument").invoke(node.getType());
        if (!Class.forName("net.minecraft.commands.arguments.StringArgument").isInstance(network)) return false;

        // A client that reads a plain word suggests nothing itself, so the node carries the constants. The client lists
        // them on its own suggestion context, and NeoForge keeps that form on client commands instead of asking a server.
        Class<?> contextType = Class.forName("net.minecraft.commands.suggestions.SuggestionContext");
        Object clientContext = Proxy.newProxyInstance(contextType.getClassLoader(), new Class<?>[] {contextType},
                (proxy, method, args) -> switch (method.getName()) {
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> "client suggestion context";
                    default -> null;
                });
        CommandDispatcher dispatcher = new CommandDispatcher();
        dispatcher.register(LiteralArgumentBuilder.<CommandSourceStack>literal("retromod_enum").then(node));
        List<String> all = suggest(dispatcher, "retromod_enum ", clientContext);
        return all.size() == Direction.values().length
                && suggest(dispatcher, "retromod_enum so", clientContext).equals(List.of("SOUTH"));
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static List<String> suggest(CommandDispatcher dispatcher, String input, Object source) {
        Suggestions suggestions = (Suggestions) dispatcher.getCompletionSuggestions(dispatcher.parse(input, source)).join();
        return suggestions.getList().stream().map(Suggestion::getText).toList();
    }
}
