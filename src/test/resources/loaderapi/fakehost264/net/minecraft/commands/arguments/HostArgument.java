package net.minecraft.commands.arguments;

import com.mojang.brigadier.StringReader;

// The fake host's own argument wrappers, which say what they wrap.
record HostArgument<T>(String description) implements SerializableArgument.BrigadierWrapper<T> {
    @Override public SerializableArgument<T> argument() { return null; }
    @Override public T parse(StringReader reader) { throw new UnsupportedOperationException(); }
    @Override public String toString() { return description; }
}
