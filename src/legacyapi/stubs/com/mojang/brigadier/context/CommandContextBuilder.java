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
    public com.mojang.brigadier.tree.CommandNode<S> getRootNode() { throw new UnsupportedOperationException(); }
    public StringRange getRange() { throw new UnsupportedOperationException(); }
    public java.util.List<ParsedCommandNode<S>> getNodes() { throw new UnsupportedOperationException(); }
    public java.util.Map<String, ParsedArgument<S, ?>> getArguments() { throw new UnsupportedOperationException(); }
    public com.mojang.brigadier.Command<S> getCommand() { throw new UnsupportedOperationException(); }
    public CommandContextBuilder<S> getChild() { throw new UnsupportedOperationException(); }
    public CommandContextBuilder<S> withNode(com.mojang.brigadier.tree.CommandNode<S> node, StringRange range) { throw new UnsupportedOperationException(); }
    public CommandContextBuilder<S> withArgument(String name, ParsedArgument<S, ?> argument) { throw new UnsupportedOperationException(); }
    public CommandContextBuilder<S> withCommand(com.mojang.brigadier.Command<S> command) { throw new UnsupportedOperationException(); }
    public CommandContextBuilder<S> withChild(CommandContextBuilder<S> child) { throw new UnsupportedOperationException(); }
}
