// Compile-only stub of a Fabric API 26.1 to 26.4 type for src/legacyapi; never packaged.
package net.fabricmc.fabric.api.item.v1;

// Fabric API injects this interface into Item.
public interface FabricItem {
    default net.minecraft.world.item.ItemStackTemplate getCraftingRemainder(net.minecraft.world.item.ItemStack stack) { throw new UnsupportedOperationException(); }
}
