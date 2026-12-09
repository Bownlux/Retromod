package net.minecraft.world.item;

/** Compile-only: 1.19.2's creative tab, built from a label with an icon, and one of its built-in tabs. */
public abstract class CreativeModeTab {
    public static CreativeModeTab TAB_MISC;

    public CreativeModeTab(String label) {
    }

    public abstract ItemStack makeIcon();
}
