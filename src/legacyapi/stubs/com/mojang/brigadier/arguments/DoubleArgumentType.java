// Compile-only stub of a Brigadier type the host ships, for src/legacyapi; never packaged.
package com.mojang.brigadier.arguments;

public class DoubleArgumentType implements ArgumentType<Double> {
    public double getMinimum() { throw new UnsupportedOperationException(); }
    public double getMaximum() { throw new UnsupportedOperationException(); }
}
