package net.minecraft.commands.suggestions;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.util.List;
import java.util.concurrent.CompletableFuture;

// A fixed list of strings that the client suggests itself, on server and client commands alike.
public record SuggestLiteralString(List<String> values) implements SerializableCustomSuggestion {
    public static final SerializableCustomSuggestion.Type<SuggestLiteralString> TYPE = new SerializableCustomSuggestion.Type<>(null);
    @Override public SerializableCustomSuggestion.Type<SuggestLiteralString> type() { return TYPE; }
    @Override public CompletableFuture<Suggestions> generate(CommandContext<? extends SuggestionContext> context, SuggestionsBuilder builder) { return Suggestions.empty(); }
}
