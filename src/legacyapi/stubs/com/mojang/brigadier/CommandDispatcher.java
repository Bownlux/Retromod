// Compile-only stub of a Brigadier type the host ships, for src/legacyapi; never packaged.
package com.mojang.brigadier;

public class CommandDispatcher<S> {
    public CommandDispatcher(com.mojang.brigadier.tree.RootCommandNode<S> root) { throw new UnsupportedOperationException(); }
    public CommandDispatcher() { throw new UnsupportedOperationException(); }
    public com.mojang.brigadier.tree.RootCommandNode<S> getRoot() { throw new UnsupportedOperationException(); }
    public ParseResults<S> parse(StringReader command, S source) { throw new UnsupportedOperationException(); }
    public int execute(ParseResults<S> parse) throws com.mojang.brigadier.exceptions.CommandSyntaxException { throw new UnsupportedOperationException(); }
    public ParseResults<S> parse(String command, S source) { throw new UnsupportedOperationException(); }
}
