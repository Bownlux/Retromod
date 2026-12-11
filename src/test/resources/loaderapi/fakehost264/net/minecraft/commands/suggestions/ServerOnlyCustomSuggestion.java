package net.minecraft.commands.suggestions;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.MinecraftServer;

// The one CustomSuggestion form 26.4 leaves open to other packages; it runs on the server and the client asks for it.
public interface ServerOnlyCustomSuggestion extends CustomSuggestion {
    @Override
    default CompletableFuture<Suggestions> generate(CommandContext<? extends SuggestionContext> context, SuggestionsBuilder builder)
            throws CommandSyntaxException {
        MinecraftServer server = Objects.requireNonNull(context.getSource().server(), "This class can only run in server suggestion context");
        return generate(server, context, builder);
    }

    CompletableFuture<Suggestions> generate(MinecraftServer server, CommandContext<? extends SuggestionContext> context,
            SuggestionsBuilder builder) throws CommandSyntaxException;

    @Override
    default SerializableCustomSuggestion serializable() { return AskServer.INSTANCE; }
}
