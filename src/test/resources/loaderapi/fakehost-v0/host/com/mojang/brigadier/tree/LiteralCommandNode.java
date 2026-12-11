/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.mojang.brigadier.tree;

public class LiteralCommandNode<S> extends CommandNode<S> {
    private final String literal;

    public LiteralCommandNode(String literal) {
        this.literal = literal;
    }

    @Override
    public String getName() {
        return literal;
    }
}
