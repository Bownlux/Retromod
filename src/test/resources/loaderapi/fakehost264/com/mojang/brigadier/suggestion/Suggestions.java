package com.mojang.brigadier.suggestion;

import java.util.concurrent.CompletableFuture;

public class Suggestions {
    public static CompletableFuture<Suggestions> empty() { return CompletableFuture.completedFuture(new Suggestions()); }
}
