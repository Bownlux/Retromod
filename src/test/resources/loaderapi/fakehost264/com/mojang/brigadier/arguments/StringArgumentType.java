package com.mojang.brigadier.arguments;

import com.mojang.brigadier.StringReader;

public class StringArgumentType implements ArgumentType<String> {
    private final StringType type;
    private StringArgumentType(StringType type) { this.type = type; }
    public static StringArgumentType word() { return new StringArgumentType(StringType.SINGLE_WORD); }
    public static StringArgumentType string() { return new StringArgumentType(StringType.QUOTABLE_PHRASE); }
    public static StringArgumentType greedyString() { return new StringArgumentType(StringType.GREEDY_PHRASE); }
    public StringType getType() { return type; }
    @Override public String parse(StringReader reader) { return reader.readRemaining(); }

    public enum StringType { SINGLE_WORD, QUOTABLE_PHRASE, GREEDY_PHRASE }
}
