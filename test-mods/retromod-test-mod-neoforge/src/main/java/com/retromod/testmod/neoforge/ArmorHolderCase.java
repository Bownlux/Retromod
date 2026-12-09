/*
 * Retromod Test Mod (NeoForge)
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.neoforge;

import net.minecraft.world.item.ArmorMaterials;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** A 1.21.1 class that extends ArmorMaterials, and items registered with registerSimpleItem(name, properties). */
final class ArmorHolderCase {

    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("retromod_test_mod_neoforge");
    private static final DeferredItem<Item> SIMPLE = ITEMS.registerSimpleItem("legacy_simple_item", new Item.Properties());

    private ArmorHolderCase() {}

    /** A holder class like Deeper and Darker's, which extends ArmorMaterials only to sit beside its constants. */
    static final class Holders extends ArmorMaterials {
    }

    static void register(IEventBus modBus) {
        ITEMS.register(modBus);
    }

    /** The holder class builds, which needs a plain base on 1.21.2 and newer. */
    static boolean holderClassBuilds() {
        return new Holders() != null;
    }

    /** Once a server runs: the item registered through the old overload exists under its id. */
    static String simpleItemRegistered() {
        return SIMPLE.isBound() && SIMPLE.get() != null ? "pass" : "fail: the item is not bound";
    }
}
