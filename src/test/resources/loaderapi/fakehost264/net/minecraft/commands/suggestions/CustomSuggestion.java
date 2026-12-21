package net.minecraft.commands.suggestions;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.util.concurrent.CompletableFuture;

public interface CustomSuggestion {
    CompletableFuture<Suggestions> generate(CommandContext<? extends SuggestionContext> context, SuggestionsBuilder builder) throws CommandSyntaxException;
    SerializableCustomSuggestion serializable();
    default <T> SuggestionProvider<T> toBrigadier() { return new BrigadierWrapper<>(this); }

    // 26.4 refuses to suggest on a source that is not a suggestion context.
    record BrigadierWrapper<T>(CustomSuggestion suggestion) implements SuggestionProvider<T> {
        @SuppressWarnings("unchecked")
        @Override
        public CompletableFuture<Suggestions> getSuggestions(CommandContext<T> context, SuggestionsBuilder builder) throws CommandSyntaxException {
            if (!(context.getSource() instanceof SuggestionContext)) throw new UnsupportedOperationException("Not a suggestion context: " + context.getSource());
            return suggestion.generate((CommandContext<? extends SuggestionContext>) (CommandContext<?>) context, builder);
        }
    }
}
