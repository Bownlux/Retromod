/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.mojang.brigadier;

import com.mojang.brigadier.tree.RootCommandNode;

public class CommandDispatcher<S> {
    private final RootCommandNode<S> root = new RootCommandNode<>();

    public RootCommandNode<S> getRoot() {
        return root;
    }
}
