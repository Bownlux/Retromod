/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.item;

import net.fabricmc.fabric.api.item.v1.FabricItemStack;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;

/** Fabric API's old per-stack item calls, answered through the interface Fabric API 26.x injects into every stack. */
public final class LegacyFabricItemStacks {

    private LegacyFabricItemStacks() {}

    /** Fabric API's old {@code stack.getRecipeRemainder()}: what crafting leaves of this stack, as its item answers per stack. */
    public static ItemStack getRecipeRemainder(Object stack) {
        ItemStackTemplate remainder = ((FabricItemStack) stack).getCraftingRemainder();
        return remainder == null ? ItemStack.EMPTY : remainder.create();
    }
}
