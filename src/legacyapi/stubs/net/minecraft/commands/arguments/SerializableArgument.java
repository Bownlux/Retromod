// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.commands.arguments;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.serialization.MapCodec;
import java.util.Collection;
import java.util.concurrent.CompletableFuture;
import net.minecraft.commands.ParseContext;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

public interface SerializableArgument<T> {
    T parse(StringReader reader, ParseContext context) throws CommandSyntaxException;
    default CompletableFuture<Suggestions> listSuggestions(CommandContext<? extends SuggestionContext> context,
            SuggestionsBuilder builder) throws CommandSyntaxException { throw new UnsupportedOperationException(); }
    Type<? extends SerializableArgument<T>> type();
    default ArgumentType<T> toBrigadier() { throw new UnsupportedOperationException(); }
    default Collection<String> getExamples() { throw new UnsupportedOperationException(); }
    static <A extends SerializableArgument<?>> Type<A> singletonType(A argument) { throw new UnsupportedOperationException(); }

    // A record on the host.
    final class Type<A extends SerializableArgument<?>> {
        public Type(MapCodec<A> codec, StreamCodec<? super RegistryFriendlyByteBuf, A> streamCodec) { throw new UnsupportedOperationException(); }
        public MapCodec<A> codec() { throw new UnsupportedOperationException(); }
        public StreamCodec<? super RegistryFriendlyByteBuf, A> streamCodec() { throw new UnsupportedOperationException(); }
    }

    interface BrigadierWrapper<T> extends ArgumentType<T> {
        SerializableArgument<T> argument();
    }
}
