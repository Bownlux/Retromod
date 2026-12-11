/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;

/** Sends old reads of the item model, special renderer, item property and item tint id mappers to 26.4's client registries. */
final class LegacyItemModelMappers264 {

    static final String HELPER = RebuiltApiClasses.ROOT + "minecraft/client/renderer/item/LegacyIdMappers";
    static final String MAPPER_GETTER = "()Lnet/minecraft/util/ExtraCodecs$LateBoundIdMapper;";

    /** Each owner of a 26.3 ID_MAPPER, which mods widen to add their own types, and the helper getter that replaces it. */
    static final String[][] MAPPERS = {
        {"net/minecraft/client/renderer/item/ItemModels", "itemModels"},
        {"net/minecraft/client/renderer/special/SpecialModelRenderers", "specialModelRenderers"},
        {"net/minecraft/client/renderer/item/properties/conditional/ConditionalItemModelProperties", "conditionalProperties"},
        {"net/minecraft/client/renderer/item/properties/numeric/RangeSelectItemModelProperties", "rangeSelectProperties"},
        {"net/minecraft/client/renderer/item/properties/select/SelectItemModelProperties", "selectProperties"},
        {"net/minecraft/client/color/item/ItemTintSources", "itemTintSources"},
    };

    private LegacyItemModelMappers264() {}

    static void register(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, HELPER);
        // 26.4 removed the fields; a read gets a mapper whose put adds the type to the registry that replaced it.
        for (String[] mapper : MAPPERS) {
            t.registerStaticFieldBridge(mapper[0], "ID_MAPPER", HELPER, mapper[1], MAPPER_GETTER, null, null);
        }
    }
}
