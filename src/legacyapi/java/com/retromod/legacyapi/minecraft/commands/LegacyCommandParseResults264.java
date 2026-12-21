/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.commands;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.context.CommandContextBuilder;
import com.mojang.brigadier.context.ParsedArgument;
import com.mojang.brigadier.context.ParsedCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import java.lang.reflect.Field;
import java.util.Map;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.ParseBox;

/** 26.3's parse results of a command 26.4 parsed, for old hooks on the command runner; it links only on 26.4 and newer. */
public final class LegacyCommandParseResults264 {

    // ParseBox.Result.parseResults, found once: 26.4 has no getter for it.
    private static volatile Field resultsField;

    private LegacyCommandParseResults264() {}

    /** The results 26.3's {@code performCommand} took: 26.4's parse of {@code result}, with {@code source} as its source. */
    public static ParseResults<CommandSourceStack> of(CommandSourceStack source, ParseBox.Result result) {
        // An old hook that cancelled the command left no parse, as it did on 26.3.
        if (result == null) return null;
        return withSource(parseOf(result), source);
    }

    /** The brigadier parse inside 26.4's parse result, which holds its parse context as the source. */
    public static ParseResults<?> parseOf(ParseBox.Result result) {
        try {
            Field field = resultsField;
            if (field == null) {
                field = ParseBox.Result.class.getDeclaredField("parseResults");
                field.setAccessible(true);
                resultsField = field;
            }
            return (ParseResults<?>) field.get(result);
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException("A mod built for 26.3 read a command's parse results, and Retromod could not read "
                    + "26.4's parse result. Report this with the mod and the log.", e);
        }
    }

    /** The command text 26.3 handed beside the results, or null when an old hook cancelled the command. */
    public static String commandString(ParseBox.Result result) {
        return result == null ? null : result.commandString();
    }

    /** 26.4's parse result for what an old hook returned: the original when it kept {@code given}, else a parse of its own. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static ParseBox.Result resultFor(ParseResults<?> returned, ParseResults<?> given, ParseBox.Result original) {
        if (returned == given) return original;
        if (returned == null) return null;
        // A listener that parsed the command again runs that parse; 26.4 runs it as the command's own source.
        return new ParseBox.Result(original.commandString(), (ParseResults) returned);
    }

    /** {@code parsed} with {@code source} at every level: 26.3 parsed with the command source, 26.4 parses with a parse context. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static <S> ParseResults<S> withSource(ParseResults<?> parsed, S source) {
        return new ParseResults<>(withSource(parsed.getContext(), source), parsed.getReader(), (Map) parsed.getExceptions());
    }

    // Each level is built again node by node, as the parse built it: brigadier's own copy loses a redirect's modifier.
    // The copy is new, so nothing an old hook does to it reaches 26.4's own parse.
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static <S> CommandContextBuilder<S> withSource(CommandContextBuilder<?> context, S source) {
        CommandContextBuilder<S> level = new CommandContextBuilder<>((CommandDispatcher) context.getDispatcher(), source,
                (CommandNode) context.getRootNode(), context.getRange().getStart());
        for (ParsedCommandNode<?> node : context.getNodes()) level.withNode((CommandNode) node.getNode(), node.getRange());
        for (Map.Entry<String, ? extends ParsedArgument<?, ?>> argument : context.getArguments().entrySet()) {
            level.withArgument(argument.getKey(), (ParsedArgument) argument.getValue());
        }
        level.withCommand((Command) context.getCommand());
        // A redirect, such as execute's run, parsed the rest of the command into a child level with the same source.
        if (context.getChild() != null) level.withChild(withSource(context.getChild(), source));
        return level;
    }
}
