// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package com.mojang.brigadier.arguments;

public class IntegerArgumentType implements ArgumentType<Integer> {
    public static IntegerArgumentType integer(int min, int max) { throw new UnsupportedOperationException(); }
    public int getMinimum() { throw new UnsupportedOperationException(); }
    public int getMaximum() { throw new UnsupportedOperationException(); }
}
