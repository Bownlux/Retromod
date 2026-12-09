package net.minecraft.world.item;

/** Compile-only: the parts of 1.19.2's item a creative tab tag uses. */
public class Item implements net.minecraft.world.level.ItemLike {
    public Item(Properties properties) {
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
