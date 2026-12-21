/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.commands;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.retromod.legacyapi.minecraft.commands.synchronization.LegacyArgumentCodec;
import net.minecraft.commands.ParseContext;
import net.minecraft.commands.arguments.SerializableArgument;
import net.minecraft.commands.suggestions.SuggestionContext;

import java.util.Collection;
import java.util.concurrent.CompletableFuture;

/** An old custom argument type in 26.4's serializable form; parsing and suggestions stay the old argument's own. */
@SuppressWarnings({"rawtypes", "unchecked"})
public final class LegacyArgument implements SerializableArgument<Object> {

    private final LegacyArgumentCodec codec;
    private final ArgumentType original;

    public LegacyArgument(LegacyArgumentCodec codec, ArgumentType<?> original) {
        this.codec = codec;
        this.original = original;
    }

    /** The mod's own argument type. */
    public ArgumentType<?> original() {
        return original;
    }

    @Override
    public Object parse(StringReader reader, ParseContext context) throws CommandSyntaxException {
        return original.parse(reader, context);
    }

    @Override
    public CompletableFuture<Suggestions> listSuggestions(CommandContext<? extends SuggestionContext> context,
            SuggestionsBuilder builder) {
        return original.listSuggestions(context, builder);
    }

    @Override
    public SerializableArgument.Type type() {
        return codec.type();
    }

    @Override
    public ArgumentType<Object> toBrigadier() {
        return new Brigadier();
    }

    @Override
    public Collection<String> getExamples() {
        return original.getExamples();
    }

    /** The node type brigadier sees: the old argument with every source the old one took, not only parse contexts. */
    private final class Brigadier implements SerializableArgument.BrigadierWrapper<Object> {

        @Override
        public SerializableArgument<Object> argument() {
            return LegacyArgument.this;
        }

        @Override
        public Object parse(StringReader reader) throws CommandSyntaxException {
            return original.parse(reader);
        }

        @Override
        public <S> Object parse(StringReader reader, S source) throws CommandSyntaxException {
            return original.parse(reader, source);
        }

        @Override
        public <S> CompletableFuture<Suggestions> listSuggestions(CommandContext<S> context, SuggestionsBuilder builder) {
            return original.listSuggestions(context, builder);
        }

        @Override
        public Collection<String> getExamples() {
            return original.getExamples();
        }

        @Override
        public String toString() {
            return "LegacyArgument[" + original + "]";
        }
    }
}
