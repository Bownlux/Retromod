/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.object;

import net.fabricmc.fabric.api.object.builder.v1.world.poi.PoiHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.function.Predicate;

/** Fabric API 1.18's point of interest registration with an occupancy predicate, on 26.1 to 26.3's PoiHelper; it links only there. */
public final class LegacyPoiHelper {

    private LegacyPoiHelper() {}

    /** The predicate decided when a villager's work site counted as taken; 1.19 moved that to the profession, so it is dropped. */
    public static PoiType register(Identifier id, int ticketCount, Predicate<?> occupied, int searchDistance, Block... blocks) {
        return PoiHelper.register(id, ticketCount, searchDistance, blocks);
    }

    /** The same for a list of block states. */
    public static PoiType register(Identifier id, int ticketCount, Predicate<?> occupied, int searchDistance,
            Iterable<BlockState> states) {
        return PoiHelper.register(id, ticketCount, searchDistance, states);
    }
}
