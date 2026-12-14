package net.minecraft.commands.suggestions;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.util.concurrent.CompletableFuture;

public class AskServer implements SerializableCustomSuggestion {
    public static final AskServer INSTANCE = new AskServer();
    public static final SerializableCustomSuggestion.Type<AskServer> TYPE = SerializableCustomSuggestion.singletonType(INSTANCE);
    @Override public CompletableFuture<Suggestions> generate(CommandContext<? extends SuggestionContext> context, SuggestionsBuilder builder) { return Suggestions.empty(); }
    @Override public SerializableCustomSuggestion.Type<AskServer> type() { return TYPE; }
}
