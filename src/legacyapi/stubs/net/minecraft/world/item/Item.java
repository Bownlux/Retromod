// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.world.item;

import net.minecraft.world.level.ItemLike;

public class Item implements ItemLike {
    public static final com.mojang.serialization.Codec<net.minecraft.core.Holder<Item>> CODEC = null;
    public Item asItem() { throw new UnsupportedOperationException(); }
    public net.minecraft.core.Holder.Reference<Item> builtInRegistryHolder() { throw new UnsupportedOperationException(); }
    public ItemStack getDefaultInstance() { throw new UnsupportedOperationException(); }
    public boolean canFitInsideContainerItems() { throw new UnsupportedOperationException(); }
    public final ItemStackTemplate getCraftingRemainder() { throw new UnsupportedOperationException(); }
    public static int getId(Item item) { throw new UnsupportedOperationException(); }
    public static Item byId(int id) { throw new UnsupportedOperationException(); }

    public static class Properties {
        public Properties setId(net.minecraft.resources.ResourceKey<Item> id) { throw new UnsupportedOperationException(); }
        public net.minecraft.resources.Identifier effectiveModel() { throw new UnsupportedOperationException(); }
        public <T> Properties component(net.minecraft.core.component.DataComponentType<T> type, T value) { throw new UnsupportedOperationException(); }
        public Properties signText() { throw new UnsupportedOperationException(); }
        public Properties useBlockDescriptionPrefix() { throw new UnsupportedOperationException(); }
        // 26.4 and newer.
        public Properties spawns(net.minecraft.world.entity.EntityType<?> type) { throw new UnsupportedOperationException(); }
    }
    public net.minecraft.core.component.DataComponentMap components() { throw new UnsupportedOperationException(); }

    public final String getDescriptionId() { throw new UnsupportedOperationException(); }
    public boolean canDestroyBlock(ItemStack stack, net.minecraft.world.level.block.state.BlockState state, net.minecraft.world.level.Level level,
            net.minecraft.core.BlockPos pos, net.minecraft.world.entity.LivingEntity user) { throw new UnsupportedOperationException(); }
    public void onCraftedBy(ItemStack stack, net.minecraft.world.entity.player.Player player) { throw new UnsupportedOperationException(); }
}
