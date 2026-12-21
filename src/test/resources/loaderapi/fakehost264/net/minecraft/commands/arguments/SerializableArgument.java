package net.minecraft.commands.arguments;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.serialization.MapCodec;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.commands.ParseContext;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

public interface SerializableArgument<T> {
    T parse(StringReader reader, ParseContext context) throws CommandSyntaxException;
    default CompletableFuture<Suggestions> listSuggestions(CommandContext<? extends SuggestionContext> context, SuggestionsBuilder builder) throws CommandSyntaxException { return Suggestions.empty(); }
    Type<? extends SerializableArgument<T>> type();
    default ArgumentType<T> toBrigadier() { throw new UnsupportedOperationException("the fake host builds no contextful wrapper"); }
    default Collection<String> getExamples() { return List.of(); }

    static <T> BrigadierWrapper<T> castOrThrow(ArgumentType<T> type) {
        if (type instanceof BrigadierWrapper<T> wrapper) return wrapper;
        throw new UnsupportedOperationException("Argument type " + type + " is not a serializable argument");
    }

    record Type<A extends SerializableArgument<?>>(MapCodec<A> codec, StreamCodec<? super RegistryFriendlyByteBuf, A> streamCodec) {}

    interface BrigadierWrapper<T> extends ArgumentType<T> {
        SerializableArgument<T> argument();
    }
}
