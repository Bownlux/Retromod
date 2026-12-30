/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26;

import com.retromod.core.RedirectKey;
import com.retromod.core.RetromodVersion;
import com.retromod.loaderapi.LoaderApiRegistration;
import com.retromod.shim.common.RebuiltApiClasses;

import java.util.List;

/** Registers batches C1, C2 and C4: the old content registries, trades, brewing and fuel 26.x moved to data and item components. */
public final class ContentRows {

    private static final String CONTENT = "com/retromod/loaderapi/fabric/v26/content/";

    /** Compiled helpers that redirected calls land on. */
    public static final List<String> HELPERS = List.of(
            CONTENT + "LegacyContentRegistries",
            CONTENT + "LegacyHoeActions",
            CONTENT + "LegacyTrades",
            CONTENT + "LegacyBrewing",
            CONTENT + "LegacyFuelTables");

    /** Shared interfaces the rename table sends the old registry types to; they stay interfaces. */
    public static final List<String> SHARED_TARGETS = List.of(
            CONTENT + "shared/LegacyCompostingChanceRegistry",
            CONTENT + "shared/LegacyFuelRegistry",
            CONTENT + "shared/LegacyPotionBrewingBuilder",
            CONTENT + "shared/LegacyBrewingBuildCallback",
            CONTENT + "shared/LegacyFuelValues",
            CONTENT + "shared/LegacyFuelValuesBuilder",
            CONTENT + "shared/LegacyFuelValueEvents",
            CONTENT + "shared/LegacyFuelBuildCallback",
            CONTENT + "shared/LegacyFuelExclusionsCallback",
            CONTENT + "shared/LegacyFuelValueContext");

    /** The first host whose fuel is the cooking_fuel item component, without vanilla's fuel table. */
    static final String FIRST_COMPONENT_FUEL_HOST = "26.3";
    static final String FUEL_BUILDER = "net/minecraft/world/level/block/entity/FuelValues$Builder";
    static final String FUEL_TABLE = "Lit/unimi/dsi/fastutil/objects/Object2IntSortedMap;";
    static final String FUEL_READS = RebuiltApiClasses.ROOT + "minecraft/world/level/block/entity/LegacyFuelValueReads";

    private ContentRows() {}

    /** Registers the helper owners and shared targets for {@code host}; the call rows come from the rename table. */
    public static void register(LoaderApiRegistration registration, String host) {
        for (String helper : HELPERS) {
            registration.claim(RedirectKey.type(helper));
            registration.transformer().registerClassOwner(helper);
        }
        for (String target : SHARED_TARGETS) registration.claim(RedirectKey.type(target));
        // The trade factory type 26.1 removed: a generated interface each mod embeds with the old
        // getOffer, which LegacyTrades calls. FARMER and the other profession reads get the profession.
        // Claimed first: a claim clears what is registered under the type, the synthetic included.
        registration.claim(RedirectKey.type(com.retromod.shim.forge.LegacyTradeBridge.ITEM_LISTING));
        registration.claim(RedirectKey.type(com.retromod.shim.forge.LegacyTradeBridge.PROFESSIONS));
        com.retromod.shim.forge.LegacyTradeBridge.registerItemListings(registration.transformer());
        if (RetromodVersion.compareMcVersions(host, FIRST_COMPONENT_FUEL_HOST) >= 0) registerFuelBuilderTable(registration);
    }

    // The old builder's values field, which Architectury widens and edits; the stand-in builder answers it as its own table.
    private static void registerFuelBuilderTable(LoaderApiRegistration registration) {
        FabricApi26Rows.shipRebuilt(registration, FUEL_READS);
        String renamed = CONTENT + "shared/LegacyFuelValuesBuilder";
        String getterDesc = "(Ljava/lang/Object;)" + FUEL_TABLE;
        // A field read reaches the bridges after the class rename on some paths, so the new owner name registers too.
        for (String owner : List.of(FUEL_BUILDER, renamed)) {
            registration.claim(RedirectKey.field(owner, "values"));
            registration.transformer().registerExactTypedFieldStaticBridge(owner, "values", FUEL_TABLE, FUEL_READS,
                    "builderValues", getterDesc, null, null);
        }
    }
}
