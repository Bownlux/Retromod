// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.util.parsing.packrat.commands;

public interface CommandArgumentParser<T> {
    // Generic in its state type on the host, which erases to this.
    T parseForCommands(CommandParserState state) throws com.mojang.brigadier.exceptions.CommandSyntaxException;
    // Static from 26.4; 26.3's was a default instance method with the same descriptor.
    static <T, O> CommandArgumentParser<T> withCodec(com.mojang.serialization.DynamicOps<O> ops, CommandArgumentParser<O> valueParser,
            com.mojang.serialization.Codec<T> codec, com.mojang.brigadier.exceptions.DynamicCommandExceptionType error) {
        throw new UnsupportedOperationException();
    }

    interface RegistryAwareState extends CommandParserState {
        net.minecraft.core.HolderGetter.Provider registries();
    }
}
