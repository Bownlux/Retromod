// Compile-only stub of a Brigadier type the host ships, for src/legacyapi; never packaged.
package com.mojang.brigadier.builder;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.suggestion.SuggestionProvider;

public class RequiredArgumentBuilder<S, T> extends ArgumentBuilder<S, RequiredArgumentBuilder<S, T>> {
    public static <S, T> RequiredArgumentBuilder<S, T> argument(String name, ArgumentType<T> type) { throw new UnsupportedOperationException(); }
    public RequiredArgumentBuilder<S, T> suggests(SuggestionProvider<S> provider) { throw new UnsupportedOperationException(); }
}
