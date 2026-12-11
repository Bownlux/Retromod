/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package net.minecraft.world.entity;

public record EntityType<T>(String id) {
    @Override
    public String toString() {
        return id;
    }
}
