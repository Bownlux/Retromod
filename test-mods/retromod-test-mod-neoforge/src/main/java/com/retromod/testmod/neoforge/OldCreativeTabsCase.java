/*
 * Retromod Test Mod (NeoForge)
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.neoforge;

import com.retromod.testmod.neoforge.legacy119.Era119Tabs;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.RegisterEvent;

/**
 * Creative tabs as a mod for 1.16 to 1.19.2 used them (legacy119 source set): an item tagged with the old
 * {@code CreativeModeTab.TAB_MISC}, and a tab of the mod's own built from a label with an item tagged with it.
 * 1.19.3 removed both. The server rebuilds the tab contents, as the client does when it opens the inventory.
 */
final class OldCreativeTabsCase {

    private static final String NAMESPACE = "retromod_test_mod_neoforge";
    private static Item misc;
    private static Item own;

    private OldCreativeTabsCase() {}

    /** Builds the old tab while the mod constructs, as old mods built theirs, and registers the tagged items. */
    static void register(IEventBus modBus) {
        // Only a translated copy links the old tab calls.
        if (!applies()) return;
        Era119Tabs.ownTab();
        modBus.addListener(OldCreativeTabsCase::registerItems);
    }

    /** Whether this copy is Retromod's translation: served from its cache, or rewritten under a -retromod name. */
    static boolean applies() {
        String location = String.valueOf(OldCreativeTabsCase.class.getProtectionDomain().getCodeSource().getLocation());
        return location.contains("retromod-cache") || location.contains("-retromod");
    }

    private static void registerItems(RegisterEvent event) {
        event.register(Registries.ITEM, helper -> {
            misc = (Item) Era119Tabs.miscItem();
            Registry.register(event.getRegistry(Registries.ITEM), id("old_tab_misc"), misc);
            own = (Item) Era119Tabs.ownItem();
            Registry.register(event.getRegistry(Registries.ITEM), id("old_tab_own"), own);
        });
    }

    /** Once the server started: the ingredients tab lists the old MISC item, and the old tab is registered and lists its item. */
    static String checkOnServer(MinecraftServer server) {
        if (misc == null || own == null) return "fail: the items were not registered";
        CreativeModeTabs.tryRebuildTabContents(server.overworld().enabledFeatures(), true, server.registryAccess());
        CreativeModeTab ingredients = (CreativeModeTab) Era119Tabs.miscTab();
        if (!ingredients.contains(new ItemStack(misc))) {
            return "fail: the item tagged with TAB_MISC is not in " + BuiltInRegistries.CREATIVE_MODE_TAB.getKey(ingredients);
        }
        CreativeModeTab ownTab = (CreativeModeTab) Era119Tabs.ownTab();
        ResourceLocation key = BuiltInRegistries.CREATIVE_MODE_TAB.getKey(ownTab);
        if (key == null || !key.equals(id("retromod_old_tab"))) return "fail: the old tab is registered as " + key;
        return ownTab.contains(new ItemStack(own)) ? "success" : "fail: the old tab does not list the item tagged with it";
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(NAMESPACE, path);
    }
}
