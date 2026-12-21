package net.minecraft.commands.arguments;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import net.minecraft.commands.ParseContext;

// The host's string argument: each factory hands out a wrapper whose network form is one shared kind.
public abstract class StringArgument implements SerializableArgument<String> {
    private static final StringArgument WORD = new Kind();
    private static final StringArgument STRING = new Kind();
    private static final StringArgument GREEDY = new Kind();

    private StringArgument() {}

    public static ArgumentType<String> word() { return new HostArgument<>("word", WORD); }
    public static ArgumentType<String> string() { return new HostArgument<>("string", STRING); }
    public static ArgumentType<String> greedyString() { return new HostArgument<>("greedyString", GREEDY); }

    @Override public String parse(StringReader reader, ParseContext context) { return reader.readRemaining(); }
    @Override public Type<? extends SerializableArgument<String>> type() { return null; }

    private static final class Kind extends StringArgument {}
}
