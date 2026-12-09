/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.crafting;

import java.util.Collection;
import java.util.List;
import java.util.stream.Stream;
import net.minecraft.core.Holder;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;

/** Forge 1.20.1's {@code CompoundIngredient}, the union of other ingredients, for a mod that subclasses it. */
public class LegacyNeoCompoundIngredient extends LegacyNeoCustomIngredient {

    private final List<Ingredient> children;

    /** Forge's {@code CompoundIngredient(children)}. */
    protected LegacyNeoCompoundIngredient(List<Ingredient> children) {
        this.children = List.copyOf(children);
    }

    /** Forge's {@code getChildren()}. */
    public Collection<Ingredient> getChildren() {
        return children;
    }

    /** Matches what any child matches. */
    @Override
    public boolean test(ItemStack stack) {
        if (stack == null) return false;
        for (Ingredient child : children) {
            if (child.test(stack)) return true;
        }
        return false;
    }

    /** Every child's items, each once. */
    @Override
    public Stream<Holder<Item>> items() {
        return children.stream().flatMap(Ingredient::items).distinct();
    }

    /** The old stack list, one stack of each item. */
    @Override
    public ItemStack[] getItems() {
        return items().map(ItemStack::new).toArray(ItemStack[]::new);
    }

    @Override
    public boolean isEmpty() {
        return items().findAny().isEmpty();
    }
}
