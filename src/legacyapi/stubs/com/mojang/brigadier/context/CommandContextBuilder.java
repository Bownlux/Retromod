// Compile-only stub of a Brigadier type the host ships, for src/legacyapi; never packaged.
package com.mojang.brigadier.context;

import com.mojang.brigadier.CommandDispatcher;

public class CommandContextBuilder<S> {
    public CommandContextBuilder(CommandDispatcher<S> dispatcher, S source, com.mojang.brigadier.tree.CommandNode<S> root, int start) {
        throw new UnsupportedOperationException();
    }
    public CommandDispatcher<S> getDispatcher() { throw new UnsupportedOperationException(); }
    public S getSource() { throw new UnsupportedOperationException(); }
    public CommandContextBuilder<S> withSource(S source) { throw new UnsupportedOperationException(); }
}
