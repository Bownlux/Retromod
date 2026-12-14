// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.commands.suggestions;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.util.List;
import java.util.concurrent.CompletableFuture;

// A record on the host: a fixed list of strings that every client suggests itself.
public final class SuggestLiteralString implements SerializableCustomSuggestion {
    public SuggestLiteralString(List<String> values) { throw new UnsupportedOperationException(); }
    public List<String> values() { throw new UnsupportedOperationException(); }
    public Type<SuggestLiteralString> type() { throw new UnsupportedOperationException(); }
    public CompletableFuture<Suggestions> generate(CommandContext<? extends SuggestionContext> context, SuggestionsBuilder builder) { throw new UnsupportedOperationException(); }
}
