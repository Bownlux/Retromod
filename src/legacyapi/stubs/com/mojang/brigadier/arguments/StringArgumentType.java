// Compile-only stub of a Brigadier type the host ships, for src/legacyapi; never packaged.
package com.mojang.brigadier.arguments;

public class StringArgumentType implements ArgumentType<String> {
    public static StringArgumentType greedyString() { throw new UnsupportedOperationException(); }
    public StringType getType() { throw new UnsupportedOperationException(); }

    public enum StringType { SINGLE_WORD, QUOTABLE_PHRASE, GREEDY_PHRASE }
}
