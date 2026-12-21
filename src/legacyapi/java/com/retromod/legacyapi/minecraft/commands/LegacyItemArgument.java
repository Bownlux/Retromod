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
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.arguments.item.ItemArgument;
import net.minecraft.commands.arguments.item.ItemInput;
import net.minecraft.commands.arguments.item.ItemParser;
import net.minecraft.core.HolderLookup;

import java.util.Collection;
import java.util.concurrent.CompletableFuture;

/** 26.3's ItemArgument as the base of an old mod's item argument; 26.4 made it a serializable argument with a private constructor. */
public class LegacyItemArgument implements ArgumentType<ItemInput> {

    // Kept as given: a mod's own context may filter the items it offers, as Sophisticated Backpacks' does.
    private final Object context;

    public LegacyItemArgument(CommandBuildContext context) {
        this.context = context;
    }

    @Override
    public ItemInput parse(StringReader reader) throws CommandSyntaxException {
        return parser().parse(reader);
    }

    @Override
    @SuppressWarnings({"rawtypes", "unchecked"})
    public <S> CompletableFuture<Suggestions> listSuggestions(CommandContext<S> context, SuggestionsBuilder builder) {
        try {
            return parser().fillSuggestions((CommandContext) context, builder);
        } catch (CommandSyntaxException unparsable) {
            // 26.3's parser had nothing to offer for text it could not read either.
            return builder.buildFuture();
        }
    }

    @Override
    public Collection<String> getExamples() {
        return ItemArgument.INSTANCE.getExamples();
    }

    /** 26.3's {@code ItemArgument.getItem}, reached through an old subclass. */
    public static ItemInput getItem(CommandContext<?> context, String name) {
        return ItemArgument.getItem(context, name);
    }

    // Built on use, since 26.4 builds commands before any registries exist. A plain 26.4 context carries only features.
    private ItemParser parser() {
        HolderLookup.Provider registries = context instanceof HolderLookup.Provider own
                ? own : LegacyRegistryLookup264.registries("ItemArgument.parse");
        return new ItemParser(registries);
    }
}
