/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.item.crafting;

import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.HolderOwner;
import net.minecraft.core.HolderSet;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeMap;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/** {@code RecipeMap.create(recipes)} from before 26.3, which built a recipe map from recipe holders. */
public final class LegacyRecipeMaps {

    private LegacyRecipeMaps() {}

    /** {@code RecipeMap.create(recipes)}: the host's map, built from a lookup that lists exactly these holders. */
    public static RecipeMap create(Iterable<RecipeHolder<?>> recipes) {
        Recipes lookup = new Recipes();
        for (RecipeHolder<?> recipe : recipes) lookup.entries.add(new Entry(lookup, recipe.id(), recipe.value()));
        // 26.3's create reads each listed element's key and value into a holder, as the old create kept the holder.
        return RecipeMap.create(lookup);
    }

    // A holder bound to its recipe from the start, since the host's own way to bind a value is closed.
    private static final class Entry extends Holder.Reference<Recipe<?>> {
        Entry(HolderOwner<Recipe<?>> owner, ResourceKey<Recipe<?>> key, Recipe<?> value) {
            super(Holder.Reference.Type.STAND_ALONE, owner, key, value);
        }
    }

    // The recipes as a lookup with no tags.
    private static final class Recipes implements HolderLookup<Recipe<?>> {
        final List<Holder.Reference<Recipe<?>>> entries = new ArrayList<>();

        @Override
        public Stream<Holder.Reference<Recipe<?>>> listElements() {
            return entries.stream();
        }

        @Override
        public Stream<HolderSet.Named<Recipe<?>>> listTags() {
            return Stream.empty();
        }

        @Override
        public Optional<Holder.Reference<Recipe<?>>> get(ResourceKey<Recipe<?>> key) {
            return entries.stream().filter(entry -> entry.key().equals(key)).findFirst();
        }

        @Override
        public Optional<HolderSet.Named<Recipe<?>>> get(TagKey<Recipe<?>> tag) {
            return Optional.empty();
        }
    }
}
