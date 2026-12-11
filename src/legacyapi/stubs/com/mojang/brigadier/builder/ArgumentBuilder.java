// Compile-only stub of a Brigadier type the host ships, for src/legacyapi; never packaged.
package com.mojang.brigadier.builder;

public abstract class ArgumentBuilder<S, T extends ArgumentBuilder<S, T>> {
    public T requires(java.util.function.Predicate<S> requirement) { throw new UnsupportedOperationException(); }
    public java.util.function.Predicate<S> getRequirement() { throw new UnsupportedOperationException(); }
}
