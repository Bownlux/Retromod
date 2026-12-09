package net.minecraft.world.item;

/** Compile-only: the parts of 1.18.2's item a disc, its client hook and a creative tab tag use. */
public class Item implements net.minecraft.world.level.ItemLike {
    public Item(Properties properties) {
    }

    public void initializeClient(java.util.function.Consumer<net.minecraftforge.client.IItemRenderProperties> consumer) {
    }

    @Override
    public Item asItem() {
        return this;
    }

    public static class Properties {
        public Properties tab(CreativeModeTab tab) {
            return this;
        }
    }
}
