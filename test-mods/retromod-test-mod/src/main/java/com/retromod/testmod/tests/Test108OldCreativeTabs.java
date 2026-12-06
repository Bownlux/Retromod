/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.fabricmc.fabric.api.client.itemgroup.FabricItemGroupBuilder;
import net.minecraft.class_1761;
import net.minecraft.class_1792;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroup;
import net.minecraft.item.ItemGroups;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.Identifier;

/**
 * Creative tabs as a 1.16 to 1.19.2 Fabric mod used them: an item tagged with the old {@code ItemGroup.MISC}, a tab from
 * Fabric API's old {@code FabricItemGroupBuilder} with an item tagged with it, and the old {@code Item.getGroup()}.
 * 1.19.3 removed all of them. The intermediary names come from compile-time stand-ins.
 */
public final class Test108OldCreativeTabs implements Test {

    private static final String MOD = "retromod_test_mod";
    public static Item misc;
    public static Item own;
    public static ItemGroup oldTab;

    @Override
    public String description() {
        return "old item group tags, an old FabricItemGroupBuilder tab and Item.getGroup() reach the current tabs";
    }

    @Override
    public TestResult run() {
        // Only 26.1 and newer bridge these on Fabric; 1.20.1 to 1.21.11 run them as they were.
        if (Test101IconButtonBuilder.hostBefore("26.1")) return TestResult.success();
        oldTab = FabricItemGroupBuilder.create(new Identifier(MOD, "old_tab")).icon(() -> new ItemStack(Items.DIAMOND)).build();
        if (oldTab == null) return TestResult.fail("the old item group builder made no tab");
        class_1792.class_1793 miscSettings = new class_1792.class_1793().method_7892(class_1761.field_7932);
        misc = Registry.register(Registries.ITEM, new Identifier(MOD, "old_tab_misc"), new Item((Item.Settings) (Object) miscSettings));
        class_1792.class_1793 ownSettings = new class_1792.class_1793().method_7892((class_1761) (Object) oldTab);
        own = Registry.register(Registries.ITEM, new Identifier(MOD, "old_tab_own"), new Item((Item.Settings) (Object) ownSettings));
        // The old getter answered the tab the item was tagged with, here the vanilla tab MISC now stands for.
        Object category = ((class_1792) (Object) misc).method_7859();
        return category == class_1761.field_7932 ? TestResult.success()
                : TestResult.fail("Item.getGroup() answered " + category + ", not the tab the item named");
    }

    /** Once the server started: the vanilla tab and the old builder's tab list their items when the game fills them. */
    public static Test checkOnServer(MinecraftServer server) {
        return new Test() {
            @Override
            public String description() {
                return "the old MISC item is in the ingredients tab, and the old builder's tab is registered and lists its item";
            }

            @Override
            public TestResult run() {
                if (Test101IconButtonBuilder.hostBefore("26.1")) return TestResult.success();
                if (misc == null || own == null || oldTab == null) return TestResult.fail("the items or the tab were not made");
                ItemGroups.updateDisplayContext(server.getOverworld().getEnabledFeatures(), true, server.getRegistryManager());
                ItemGroup ingredients = (ItemGroup) (Object) class_1761.field_7932;
                if (!ingredients.contains(new ItemStack(misc))) {
                    return TestResult.fail("the item tagged with MISC is not in " + Registries.ITEM_GROUP.getId(ingredients));
                }
                Identifier id = Registries.ITEM_GROUP.getId(oldTab);
                if (id == null || !id.toString().equals(MOD + ":old_tab")) return TestResult.fail("the old builder's tab is registered as " + id);
                return oldTab.contains(new ItemStack(own)) ? TestResult.success()
                        : TestResult.fail("the old builder's tab does not list the item tagged with it");
            }
        };
    }
}
