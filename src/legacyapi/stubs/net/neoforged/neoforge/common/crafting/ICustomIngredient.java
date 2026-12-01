// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.neoforged.neoforge.common.crafting;

import java.util.stream.Stream;
import net.minecraft.core.Holder;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;

// NeoForge 21.2 to 26.3 shape; 21.1 answered getItems() with stacks instead of items().
public interface ICustomIngredient {
    boolean test(ItemStack stack);
    Stream<Holder<Item>> items();
    boolean isSimple();
    IngredientType<?> getType();
    default Ingredient toVanilla() { throw new UnsupportedOperationException(); }
}
