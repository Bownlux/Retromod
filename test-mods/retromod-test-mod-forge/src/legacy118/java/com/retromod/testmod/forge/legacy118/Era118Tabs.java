/*
 * Retromod Test Mod (Forge)
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.forge.legacy118;

import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Creative tabs as a Forge mod for 1.16 to 1.19.2 used them, compiled against stand-ins; they return plain types. */
public final class Era118Tabs {

    private static Object ownTab;

    private Era118Tabs() {}

    /** The old built-in miscellaneous tab, which 1.19.3 removed. */
    public static Object miscTab() {
        return CreativeModeTab.TAB_MISC;
    }

    /** An item tagged with the old miscellaneous tab. */
    public static Object miscItem() {
        return new Item(new Item.Properties().tab(CreativeModeTab.TAB_MISC));
    }

    /** The mod's own tab, built from a label as before 1.19.3, once. */
    public static synchronized Object ownTab() {
        if (ownTab == null) {
            ownTab = new CreativeModeTab("retromod_old_tab") {
                @Override
                public ItemStack makeIcon() {
                    return new ItemStack(Items.DIAMOND);
                }
            };
        }
        return ownTab;
    }

    /** An item tagged with the mod's own old tab. */
    public static Object ownItem() {
        return new Item(new Item.Properties().tab((CreativeModeTab) ownTab()));
    }
}
