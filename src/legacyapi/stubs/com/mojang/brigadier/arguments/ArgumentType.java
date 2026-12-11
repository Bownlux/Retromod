// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package com.mojang.brigadier.arguments;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.util.Collection;
import java.util.concurrent.CompletableFuture;

public interface ArgumentType<T> {
    // Abstract on the host except where noted; default here so the other stubs need no bodies.
    default T parse(StringReader reader) throws CommandSyntaxException { throw new UnsupportedOperationException(); }
    default <S> T parse(StringReader reader, S source) throws CommandSyntaxException { throw new UnsupportedOperationException(); }
    default <S> CompletableFuture<Suggestions> listSuggestions(CommandContext<S> context, SuggestionsBuilder builder) { throw new UnsupportedOperationException(); }
    default Collection<String> getExamples() { throw new UnsupportedOperationException(); }
}
