/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.mojang.brigadier.tree;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

public abstract class CommandNode<S> {
    private final Map<String, CommandNode<S>> children = new LinkedHashMap<>();

    public abstract String getName();

    public Collection<CommandNode<S>> getChildren() {
        return children.values();
    }

    public void addChild(CommandNode<S> node) {
        children.putIfAbsent(node.getName(), node);
    }
}
