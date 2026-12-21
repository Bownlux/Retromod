/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.item;

import net.fabricmc.fabric.api.item.v1.FabricItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;

/** Fabric API's old per-item calls, answered through the interface Fabric API 26.x injects into every item; it links on 26.1 and newer. */
public final class LegacyFabricItems {

    private LegacyFabricItems() {}

    /** {@code item.getRecipeRemainder(stack)}: 26.x answers with a template, which becomes a fresh stack. */
    public static ItemStack getRecipeRemainder(Object item, ItemStack stack) {
        ItemStackTemplate remainder = ((FabricItem) item).getCraftingRemainder(stack);
        return remainder == null ? ItemStack.EMPTY : remainder.create();
    }
}
