/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.mojang.brigadier.tree;

public class RootCommandNode<S> extends CommandNode<S> {
    @Override
    public String getName() {
        return "";
    }
}
