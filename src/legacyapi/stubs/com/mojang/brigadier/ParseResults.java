// Compile-only stub of a Brigadier type the host ships, for src/legacyapi; never packaged.
package com.mojang.brigadier;

public class ParseResults<S> {
    public ParseResults(com.mojang.brigadier.context.CommandContextBuilder<S> context, ImmutableStringReader reader,
            java.util.Map<com.mojang.brigadier.tree.CommandNode<S>, com.mojang.brigadier.exceptions.CommandSyntaxException> exceptions) {
        throw new UnsupportedOperationException();
    }
    public com.mojang.brigadier.context.CommandContextBuilder<S> getContext() { throw new UnsupportedOperationException(); }
    public ImmutableStringReader getReader() { throw new UnsupportedOperationException(); }
    public java.util.Map<com.mojang.brigadier.tree.CommandNode<S>, com.mojang.brigadier.exceptions.CommandSyntaxException> getExceptions() { throw new UnsupportedOperationException(); }
}
