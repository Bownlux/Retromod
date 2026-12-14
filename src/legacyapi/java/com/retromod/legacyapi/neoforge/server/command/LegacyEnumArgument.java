/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.server.command;

import com.mojang.brigadier.LiteralMessage;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.minecraft.commands.arguments.SerializableArgument;
import net.minecraft.commands.arguments.StringArgument;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/** NeoForge 26.3's enum command argument, which 26.4 removed: one constant of an enum, typed by its exact name. */
// 26.4 builds and sends only serializable arguments; this one reaches every client as a plain word.
public final class LegacyEnumArgument<T extends Enum<T>> implements SerializableArgument.BrigadierWrapper<T> {

    private static final SimpleCommandExceptionType UNKNOWN_VALUE =
            new SimpleCommandExceptionType(new LiteralMessage("Unknown value"));

    private final Class<T> enumClass;

    private LegacyEnumArgument(Class<T> enumClass) {
        this.enumClass = enumClass;
    }

    /** The argument for one enum's constants, as the old factory made it. */
    public static <R extends Enum<R>> LegacyEnumArgument<R> enumArgument(Class<R> enumClass) {
        return new LegacyEnumArgument<>(enumClass);
    }

    /** What clients receive: vanilla's word argument, which reads the same text; only the server turns it into a constant. */
    @Override
    @SuppressWarnings({"rawtypes", "unchecked"})
    public SerializableArgument<T> argument() {
        // A registered type of Retromod's own would stop every client that lacks Retromod from reading the command tree.
        return ((SerializableArgument.BrigadierWrapper) StringArgument.word()).argument();
    }

    @Override
    public T parse(StringReader reader) throws CommandSyntaxException {
        int start = reader.getCursor();
        String typed = reader.readUnquotedString();
        for (T constant : enumClass.getEnumConstants()) {
            if (constant.name().equals(typed)) return constant;
        }
        // The cursor goes back to the word, so the error points at it as brigadier's own errors do.
        reader.setCursor(start);
        String message = "Unknown value '" + typed + "', expected one of: " + String.join(", ", getExamples());
        throw new CommandSyntaxException(UNKNOWN_VALUE, new LiteralMessage(message), reader.getString(), start);
    }

    @Override
    public <S> CompletableFuture<Suggestions> listSuggestions(CommandContext<S> context, SuggestionsBuilder builder) {
        String typed = builder.getRemainingLowerCase();
        for (T constant : enumClass.getEnumConstants()) {
            if (constant.name().toLowerCase(Locale.ROOT).startsWith(typed)) builder.suggest(constant.name());
        }
        return builder.buildFuture();
    }

    @Override
    public Collection<String> getExamples() {
        List<String> names = new ArrayList<>();
        for (T constant : enumClass.getEnumConstants()) names.add(constant.name());
        return names;
    }
}
