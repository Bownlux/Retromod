// Compile-only stub of a Brigadier type the host ships, for src/legacyapi; never packaged.
package com.mojang.brigadier.context;

public class CommandContext<S> {
    public S getSource() { throw new UnsupportedOperationException(); }
    public CommandContext<S> copyFor(S source) { throw new UnsupportedOperationException(); }
}
