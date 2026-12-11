// Compile-only stub of a Fabric API 26.1 to 26.4 host type for src/legacyapi; never packaged.
package net.fabricmc.fabric.api.recipe.v1.ingredient;

import java.util.stream.Stream;
import net.minecraft.core.Holder;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

public interface CustomIngredient {
    boolean test(ItemStack stack);
    Stream<Holder<Item>> items();
    boolean requiresTesting();
    CustomIngredientSerializer<?> getSerializer();
}
