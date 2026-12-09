/*
 * Retromod Test Mod (Forge)
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.forge;

import com.retromod.testmod.forge.legacy118.Era118Tabs;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegisterEvent;

/**
 * Creative tabs as a Forge mod for 1.16 to 1.19.2 used them (legacy118 source set): an item tagged with the old
 * {@code CreativeModeTab.TAB_MISC}, and a tab of the mod's own built from a label with an item tagged with it.
 * 1.19.3 removed both. The server rebuilds the tab contents, as the client does when it opens the inventory.
 */
final class OldCreativeTabsCase {

    private static final String NAMESPACE = "retromod_test_mod_forge";
    private static Item misc;
    private static Item own;

    private OldCreativeTabsCase() {}

    /** Builds the old tab while the mod constructs, as old mods built theirs, and registers the tagged items. */
    static void register(IEventBus modBus) {
        // Only a translated copy links the old tab calls.
        if (!Era118Checks.translated()) return;
        Era118Tabs.ownTab();
        modBus.addListener(OldCreativeTabsCase::registerItems);
    }

    /** Whether the server half has anything to check. */
    static boolean applies() {
        return Era118Checks.translated();
    }

    private static void registerItems(RegisterEvent event) {
        event.register(ForgeRegistries.Keys.ITEMS, helper -> {
            misc = (Item) Era118Tabs.miscItem();
            helper.register(new ResourceLocation(NAMESPACE, "old_tab_misc"), misc);
            own = (Item) Era118Tabs.ownItem();
            helper.register(new ResourceLocation(NAMESPACE, "old_tab_own"), own);
        });
    }

    /** Once the server started: the ingredients tab lists the old MISC item, and the old tab is registered and lists its item. */
    static String checkOnServer(MinecraftServer server) {
        if (misc == null || own == null) return "fail: the items were not registered";
        CreativeModeTabs.tryRebuildTabContents(server.overworld().enabledFeatures(), true, server.registryAccess());
        CreativeModeTab ingredients = (CreativeModeTab) Era118Tabs.miscTab();
        if (!ingredients.contains(new ItemStack(misc))) {
            return "fail: the item tagged with TAB_MISC is not in " + BuiltInRegistries.CREATIVE_MODE_TAB.getKey(ingredients);
        }
        CreativeModeTab ownTab = (CreativeModeTab) Era118Tabs.ownTab();
        ResourceLocation id = BuiltInRegistries.CREATIVE_MODE_TAB.getKey(ownTab);
        if (id == null || !id.toString().equals(NAMESPACE + ":retromod_old_tab")) return "fail: the old tab is registered as " + id;
        return ownTab.contains(new ItemStack(own)) ? "success" : "fail: the old tab does not list the item tagged with it";
    }
}
