// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.commands.suggestions;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.MinecraftServer;

public interface ServerOnlyCustomSuggestion extends CustomSuggestion {
    default CompletableFuture<Suggestions> generate(CommandContext<? extends SuggestionContext> context, SuggestionsBuilder builder)
            throws CommandSyntaxException { throw new UnsupportedOperationException(); }
    CompletableFuture<Suggestions> generate(MinecraftServer server, CommandContext<? extends SuggestionContext> context,
            SuggestionsBuilder builder) throws CommandSyntaxException;
    default SerializableCustomSuggestion serializable() { throw new UnsupportedOperationException(); }
}
