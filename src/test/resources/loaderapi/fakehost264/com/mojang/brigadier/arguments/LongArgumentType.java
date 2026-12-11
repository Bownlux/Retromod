package com.mojang.brigadier.arguments;

import com.mojang.brigadier.StringReader;

public class LongArgumentType implements ArgumentType<Long> {
    private final long minimum;
    private final long maximum;
    private LongArgumentType(long minimum, long maximum) { this.minimum = minimum; this.maximum = maximum; }
    public static LongArgumentType longArg() { return new LongArgumentType(Long.MIN_VALUE, Long.MAX_VALUE); }
    public static LongArgumentType longArg(long min, long max) { return new LongArgumentType(min, max); }
    public long getMinimum() { return minimum; }
    public long getMaximum() { return maximum; }
    @Override public Long parse(StringReader reader) { return Long.valueOf(reader.readRemaining()); }
}
