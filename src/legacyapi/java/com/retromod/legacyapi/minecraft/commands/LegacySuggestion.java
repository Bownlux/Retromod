/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.commands;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.minecraft.commands.ServerPlayerSuggestionContext;
import net.minecraft.commands.suggestions.ServerOnlyCustomSuggestion;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.concurrent.CompletableFuture;

/** A plain suggestion provider in 26.4's custom suggestion form: the client asks the server, which runs the old provider. */
// CustomSuggestion is sealed on 26.4; its server-only form is the one open to other packages.
@SuppressWarnings({"rawtypes", "unchecked"})
final class LegacySuggestion implements ServerOnlyCustomSuggestion {

    private final SuggestionProvider provider;

    LegacySuggestion(SuggestionProvider provider) {
        this.provider = provider;
    }

    @Override
    public CompletableFuture<Suggestions> generate(CommandContext<? extends SuggestionContext> context,
            SuggestionsBuilder builder) throws CommandSyntaxException {
        // A Fabric client command suggests on the client, which has no server; the inherited form would stop there.
        return generate(context.getSource().server(), context, builder);
    }

    @Override
    public CompletableFuture<Suggestions> generate(MinecraftServer server, CommandContext<? extends SuggestionContext> context,
            SuggestionsBuilder builder) throws CommandSyntaxException {
        // 26.4 suggests on a player's suggestion context; the old provider was written for the player's command source.
        if (context.getSource() instanceof ServerPlayerSuggestionContext playerContext
                && playerContext.entity() instanceof ServerPlayer player) {
            CommandContext forStack = ((CommandContext) context).copyFor(player.createCommandSourceStack());
            return provider.getSuggestions(forStack, builder);
        }
        return provider.getSuggestions(context, builder);
    }
}
