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
import net.minecraft.commands.suggestions.SerializableCustomSuggestion;
import net.minecraft.commands.suggestions.SuggestionContext;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.concurrent.CompletableFuture;

/** A plain suggestion provider on a NeoForge client command, run on the client with NeoForge's client command source. */
// NeoForge 26.4 suggests a server-asked form on a client command with a source Minecraft's wrapper refuses, so this
// form is never server-asked. Client commands are never sent, so its own unregistered type never reaches a network.
@SuppressWarnings({"rawtypes", "unchecked"})
final class LegacyClientSuggestion implements SerializableCustomSuggestion {

    private final SuggestionProvider provider;
    private final Method clientSource;
    private final SerializableCustomSuggestion.Type type;

    LegacyClientSuggestion(SuggestionProvider provider, Method clientSource) {
        this.provider = provider;
        this.clientSource = clientSource;
        this.type = SerializableCustomSuggestion.singletonType(this);
    }

    @Override
    public SerializableCustomSuggestion.Type type() {
        return type;
    }

    @Override
    public CompletableFuture<Suggestions> generate(CommandContext<? extends SuggestionContext> context,
            SuggestionsBuilder builder) throws CommandSyntaxException {
        // The client suggests on its own suggestion context; the old provider was written for NeoForge's command source.
        CommandContext forSource = ((CommandContext) context).copyFor(clientSource());
        return provider.getSuggestions(forSource, builder);
    }

    private Object clientSource() {
        try {
            return clientSource.invoke(null);
        } catch (InvocationTargetException e) {
            throw new IllegalStateException("NeoForge could not give the client command source for an old suggestion",
                    e.getCause());
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("NeoForge's client command source is not public", e);
        }
    }
}
