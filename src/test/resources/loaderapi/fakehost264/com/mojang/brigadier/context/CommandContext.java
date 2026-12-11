package com.mojang.brigadier.context;

public class CommandContext<S> {
    private final S source;
    public CommandContext(S source) { this.source = source; }
    public S getSource() { return source; }
    public CommandContext<S> copyFor(S source) { return this.source == source ? this : new CommandContext<>(source); }
}
