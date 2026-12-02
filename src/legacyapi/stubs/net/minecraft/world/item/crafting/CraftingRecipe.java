// Compile-only stub of a 1.21.2 to 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.world.item.crafting;

import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;

public interface CraftingRecipe extends Recipe<CraftingInput> {
    default NonNullList<ItemStack> getRemainingItems(CraftingInput input) { throw new UnsupportedOperationException(); }
    static NonNullList<ItemStack> defaultCraftingReminder(CraftingInput input) { throw new UnsupportedOperationException(); }
}
