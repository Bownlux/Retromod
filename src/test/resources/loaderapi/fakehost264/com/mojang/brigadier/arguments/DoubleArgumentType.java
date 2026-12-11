package com.mojang.brigadier.arguments;

import com.mojang.brigadier.StringReader;

public class DoubleArgumentType implements ArgumentType<Double> {
    private final double minimum;
    private final double maximum;
    private DoubleArgumentType(double minimum, double maximum) { this.minimum = minimum; this.maximum = maximum; }
    public static DoubleArgumentType doubleArg() { return new DoubleArgumentType(-Double.MAX_VALUE, Double.MAX_VALUE); }
    public static DoubleArgumentType doubleArg(double min, double max) { return new DoubleArgumentType(min, max); }
    public double getMinimum() { return minimum; }
    public double getMaximum() { return maximum; }
    @Override public Double parse(StringReader reader) { return Double.valueOf(reader.readRemaining()); }
}
