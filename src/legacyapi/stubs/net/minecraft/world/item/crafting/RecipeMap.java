// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.world.item.crafting;

import java.util.Collection;

public class RecipeMap {
    public static RecipeMap create(net.minecraft.core.HolderLookup<Recipe<?>> recipes) { throw new UnsupportedOperationException(); }
    public <I extends RecipeInput, T extends Recipe<I>> Collection<RecipeHolder<T>> byType(RecipeType<T> type) { throw new UnsupportedOperationException(); }
}
