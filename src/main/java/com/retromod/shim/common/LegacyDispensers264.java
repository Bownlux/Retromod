/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;

/** Rebuilds 26.3's item dispenser API on 26.4, which dispenses from data-driven behaviors set per item. */
public final class LegacyDispensers264 {

    static final String OLD = "net/minecraft/core/dispenser/";
    static final String REBUILT = RebuiltApiClasses.ROOT + "minecraft/core/dispenser/";
    static final String DISPENSERS = REBUILT + "LegacyDispensers";
    static final String BEHAVIOR = REBUILT + "LegacyDispenseItemBehavior";
    static final String DISPENSER_BLOCK = "net/minecraft/world/level/block/DispenserBlock";

    // The removed behavior classes and their rebuilt stand-ins, which mods subclass and register as before.
    static final String[][] CLASSES = {
        {"DispenseItemBehavior", "LegacyDispenseItemBehavior"},
        {"DefaultDispenseItemBehavior", "LegacyDefaultDispenseItemBehavior"},
        {"OptionalDispenseItemBehavior", "LegacyOptionalDispenseItemBehavior"},
        {"ProjectileDispenseBehavior", "LegacyProjectileDispenseBehavior"},
        // Removed in 1.21; 1.20.1 mods still extend it.
        {"AbstractProjectileDispenseBehavior", "LegacyAbstractProjectileDispenseBehavior"},
        {"ShulkerBoxDispenseBehavior", "LegacyShulkerBoxDispenseBehavior"},
        {"ShearsDispenseItemBehavior", "LegacyShearsDispenseItemBehavior"},
        {"BoatDispenseItemBehavior", "LegacyBoatDispenseItemBehavior"},
    };

    private LegacyDispensers264() {}

    /** Registers the rebuilt classes and the registry calls; the 26.4 shim calls this inside its host-code window. */
    public static void register(RetromodTransformer t) {
        for (String[] pair : CLASSES) {
            RebuiltApiClasses.registerTree(t, REBUILT + pair[1]);
            t.registerClassRedirect(OLD + pair[0], REBUILT + pair[1]);
        }
        RebuiltApiClasses.registerTree(t, DISPENSERS);
        String itemLike = "Lnet/minecraft/world/level/ItemLike;";
        String registerDesc = "(" + itemLike + "L" + BEHAVIOR + ";)V";
        // A call compiled against 26.3 names the old interface until the class move rewrites it, so both spellings register.
        for (String behavior : new String[] {OLD + "DispenseItemBehavior", BEHAVIOR}) {
            t.registerMethodRedirect(DISPENSER_BLOCK, "registerBehavior", "(" + itemLike + "L" + behavior + ";)V",
                    DISPENSERS, "registerBehavior", registerDesc);
        }
        t.registerMethodRedirect(DISPENSER_BLOCK, "registerProjectileBehavior", "(" + itemLike + ")V",
                DISPENSERS, "registerProjectileBehavior", "(" + itemLike + ")V");
        t.registerStaticFieldBridge(DISPENSER_BLOCK, "DISPENSER_REGISTRY", DISPENSERS, "registry", "()Ljava/util/Map;", null, null);
    }
}
