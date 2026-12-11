package com.mojang.brigadier.arguments;

import com.mojang.brigadier.StringReader;

public class FloatArgumentType implements ArgumentType<Float> {
    private final float minimum;
    private final float maximum;
    private FloatArgumentType(float minimum, float maximum) { this.minimum = minimum; this.maximum = maximum; }
    public static FloatArgumentType floatArg() { return new FloatArgumentType(-Float.MAX_VALUE, Float.MAX_VALUE); }
    public static FloatArgumentType floatArg(float min, float max) { return new FloatArgumentType(min, max); }
    public float getMinimum() { return minimum; }
    public float getMaximum() { return maximum; }
    @Override public Float parse(StringReader reader) { return Float.valueOf(reader.readRemaining()); }
}
