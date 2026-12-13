/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.commands;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.tree.RootCommandNode;
import java.lang.reflect.Field;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.ParseBox;

/** The old dispatcher over 26.4's command tree: parsing and running with a command source go through 26.4's parse box. */
public final class LegacyCommandDispatcherView264 extends CommandDispatcher<Object> {

    // ParseBox.Result.parseResults, found once: 26.4 has no getter for it.
    private static volatile Field resultsField;

    private final ParseBox parseBox;

    @SuppressWarnings({"unchecked", "rawtypes"})
    LegacyCommandDispatcherView264(RootCommandNode<?> root, ParseBox parseBox) {
        super((RootCommandNode) root);
        this.parseBox = parseBox;
    }

    @Override
    public ParseResults<Object> parse(String command, Object source) {
        return parse(new StringReader(command), source);
    }

    @Override
    @SuppressWarnings("unchecked")
    public ParseResults<Object> parse(StringReader command, Object source) {
        // 26.4 parses only inside its parse context, so a command source is parsed as the context it makes.
        if (!(source instanceof CommandSourceStack stack)) return super.parse(command, source);
        return (ParseResults<Object>) resultsOf(parseBox.parse(command, LegacyParseContext264.of(stack)));
    }

    @Override
    public int execute(ParseResults<Object> parse) throws CommandSyntaxException {
        if (parse.getContext().getSource() instanceof LegacyParseContext264 context && context.source() != null) {
            String command = parse.getReader().getString();
            ParseBox.Result result = LegacyCommandMembers264.result(parse, command);
            // Unparsed text or an unknown command throws here, as brigadier's execute did; 26.4's runner only tells the source.
            result.unpack();
            // A parse made above runs as its source through 26.4's command runner, which returns no count.
            Commands.performCommand(context.source(), result, command);
            return 1;
        }
        return super.execute(parse);
    }

    /** The brigadier results inside 26.4's parse result. */
    static ParseResults<?> resultsOf(ParseBox.Result result) {
        try {
            Field field = resultsField;
            if (field == null) {
                field = ParseBox.Result.class.getDeclaredField("parseResults");
                field.setAccessible(true);
                resultsField = field;
            }
            return (ParseResults<?>) field.get(result);
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException("A mod built for 26.3 parsed a command through the old dispatcher, and Retromod "
                    + "could not read 26.4's parse result. Report this with the mod and the log.", e);
        }
    }

    /** {@code commands.getDispatcher()} as a view of the tree in {@code parseBox}. */
    static LegacyCommandDispatcherView264 over(CommandDispatcher<?> tree, ParseBox parseBox) {
        return new LegacyCommandDispatcherView264(tree.getRoot(), parseBox);
    }
}
