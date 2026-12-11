/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.trade;

import net.minecraft.resources.Identifier;

/** Fabric API 1.21's wandering trader pool ids, which Retromod maps to 26.x's buying, common and uncommon trade lists. */
public final class LegacyWandererPools {

    public static final Identifier BUY_ITEMS_POOL = Identifier.withDefaultNamespace("buy_items");
    public static final Identifier SELL_SPECIAL_ITEMS_POOL = Identifier.withDefaultNamespace("sell_special_items");
    public static final Identifier SELL_COMMON_ITEMS_POOL = Identifier.withDefaultNamespace("sell_common_items");

    private LegacyWandererPools() {}
}
