// Compile-only stub of a Fabric API 26.1 to 26.3 type for src/legacyapi; never packaged.
package net.fabricmc.fabric.api.item.v1;

// Fabric API injects this interface into ItemStack.
public interface FabricItemStack {
    default net.minecraft.world.item.ItemStackTemplate getCraftingRemainder() { throw new UnsupportedOperationException(); }
}
