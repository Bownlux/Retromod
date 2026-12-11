// Compile-only stub of a Brigadier type the host ships, for src/legacyapi; never packaged.
package com.mojang.brigadier.arguments;

public class LongArgumentType implements ArgumentType<Long> {
    public long getMinimum() { throw new UnsupportedOperationException(); }
    public long getMaximum() { throw new UnsupportedOperationException(); }
}
