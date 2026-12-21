// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.commands.arguments.item;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

public class ItemParser {
    // 26.4 shape: the parser reads its items through holder getters.
    public ItemParser(net.minecraft.core.HolderGetter.Provider registries) { throw new UnsupportedOperationException(); }
    public ItemInput parse(StringReader reader) throws CommandSyntaxException { throw new UnsupportedOperationException(); }
    // 26.4 shape: suggestions take the command context.
    public java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> fillSuggestions(
            com.mojang.brigadier.context.CommandContext<? extends net.minecraft.commands.suggestions.SuggestionContext> context,
            com.mojang.brigadier.suggestion.SuggestionsBuilder builder) throws CommandSyntaxException {
        throw new UnsupportedOperationException();
    }
}
