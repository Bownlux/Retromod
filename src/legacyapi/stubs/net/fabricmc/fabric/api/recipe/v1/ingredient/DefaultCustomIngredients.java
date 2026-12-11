// Compile-only stub of a Fabric API 26.1 to 26.4 host type for src/legacyapi; never packaged.
package net.fabricmc.fabric.api.recipe.v1.ingredient;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;

public final class DefaultCustomIngredients {
    private DefaultCustomIngredients() {}
    public static Ingredient components(ItemStack stack) { throw new UnsupportedOperationException(); }
    public static Ingredient customData(Ingredient base, CompoundTag nbt) { throw new UnsupportedOperationException(); }
}
