package com.mojang.brigadier.arguments;

import com.mojang.brigadier.StringReader;

public class IntegerArgumentType implements ArgumentType<Integer> {
    private final int minimum;
    private final int maximum;
    private IntegerArgumentType(int minimum, int maximum) { this.minimum = minimum; this.maximum = maximum; }
    public static IntegerArgumentType integer() { return new IntegerArgumentType(Integer.MIN_VALUE, Integer.MAX_VALUE); }
    public static IntegerArgumentType integer(int min, int max) { return new IntegerArgumentType(min, max); }
    public int getMinimum() { return minimum; }
    public int getMaximum() { return maximum; }
    @Override public Integer parse(StringReader reader) { return Integer.valueOf(reader.readRemaining()); }
}
