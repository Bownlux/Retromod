// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.commands.suggestions;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.util.concurrent.CompletableFuture;

public interface CustomSuggestion {
    CompletableFuture<Suggestions> generate(CommandContext<? extends SuggestionContext> context, SuggestionsBuilder builder)
            throws CommandSyntaxException;
    SerializableCustomSuggestion serializable();
    default <T> SuggestionProvider<T> toBrigadier() { throw new UnsupportedOperationException(); }

    // A record on the host.
    final class BrigadierWrapper<T> implements SuggestionProvider<T> {
        public CompletableFuture<Suggestions> getSuggestions(CommandContext<T> context, SuggestionsBuilder builder) { throw new UnsupportedOperationException(); }
    }
}
