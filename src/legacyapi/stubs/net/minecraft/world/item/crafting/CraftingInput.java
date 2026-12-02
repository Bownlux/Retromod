// Compile-only stub of a 1.21 to 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.world.item.crafting;

import net.minecraft.world.item.ItemStack;

public final class CraftingInput implements RecipeInput {
    public static CraftingInput of(int width, int height, java.util.List<ItemStack> items) { throw new UnsupportedOperationException(); }
    @Override public ItemStack getItem(int slot) { throw new UnsupportedOperationException(); }
    @Override public int size() { throw new UnsupportedOperationException(); }
}
