/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.objectweb.asm.tree.ClassNode;

import java.util.function.Function;

/** Points a 1.21.1 mod's {@code StackedContents} at {@code StackedItemContents}, which took its job in 1.21.2. */
public final class LegacyStackedContentsBridge {

    static final String OLD = "net/minecraft/world/entity/player/StackedContents";
    static final String ITEMS = "net/minecraft/world/entity/player/StackedItemContents";
    static final String HELPER = RebuiltApiClasses.ROOT + "minecraft/world/entity/player/LegacyStackedContents";
    static final String FIRST_HOST = "1.21.2";
    // The counter leaves out empty ingredients with Ingredient.isEmpty(), which 1.21.4 added.
    static final String FIRST_COUNTER_HOST = "1.21.4";
    static final String INGREDIENT = "net/minecraft/world/item/crafting/Ingredient";
    private static final String RECIPE = "Lnet/minecraft/world/item/crafting/Recipe;";
    private static final String HOLDER = "Lnet/minecraft/world/item/crafting/RecipeHolder;";
    private static final String INTS = "Lit/unimi/dsi/fastutil/ints/IntList;";
    private static final String STACK = "Lnet/minecraft/world/item/ItemStack;";
    private static final String OUTPUT = "Lnet/minecraft/world/entity/player/StackedContents$Output;";

    private LegacyStackedContentsBridge() {}

    public static void register(RetromodTransformer t) {
        register(t, ClassResourceInspector::read);
    }

    static void register(RetromodTransformer t, Function<String, ClassNode> host) {
        if (!hostCountsItems(host)) return;
        // StackedContents became a generic counter that newer mods use under the same name, so only a mod known
        // to be older moves to the item counter.
        t.registerClassRedirect(OLD, ITEMS);
        t.limitClassRedirectToKnownModsBefore(OLD, FIRST_HOST);
        RebuiltApiClasses.registerTree(t, HELPER);
        // The calls that took an IntList of item ids, and the id helpers, after the move.
        String items = "L" + ITEMS + ";";
        instance(t, "canCraft", "(" + RECIPE + INTS + ")Z", items);
        instance(t, "canCraft", "(" + RECIPE + INTS + "I)Z", items);
        instance(t, "getBiggestCraftableStack", "(" + HOLDER + INTS + ")I", items);
        instance(t, "getBiggestCraftableStack", "(" + HOLDER + "I" + INTS + ")I", items);
        t.registerMethodRedirect(ITEMS, "getStackingIndex", "(" + STACK + ")I", HELPER, "getStackingIndex", "(" + STACK + ")I");
        t.registerMethodRedirect(ITEMS, "fromStackingIndex", "(I)" + STACK, HELPER, "fromStackingIndex", "(I)" + STACK);
    }

    private static void instance(RetromodTransformer t, String name, String desc, String receiver) {
        t.registerMethodRedirect(ITEMS, name, desc, HELPER, name, "(" + receiver + desc.substring(1), true);
    }

    /** Whether the host has the item counter and ingredient check the helper calls; offline, the version decides. */
    static boolean hostCountsItems(Function<String, ClassNode> host) {
        ClassNode items = host.apply(ITEMS);
        if (items == null) return RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, FIRST_COUNTER_HOST) >= 0;
        ClassNode ingredient = host.apply(INGREDIENT);
        return items.methods.stream().anyMatch(m -> m.name.equals("canCraft") && m.desc.equals("(" + RECIPE + "I" + OUTPUT + ")Z"))
                && ingredient != null && ingredient.methods.stream().anyMatch(m -> m.name.equals("isEmpty") && m.desc.equals("()Z"));
    }
}
