/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.object;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Predicate;

/** Fabric API's point of interest registration on 26.4, which removed PoiHelper; it links only on 26.4 and newer. */
public final class LegacyPoiHelper264 {

    private LegacyPoiHelper264() {}

    /** {@code register(id, ticketCount, searchDistance, blocks)}: every state of each block. */
    public static PoiType register(Identifier id, int ticketCount, int searchDistance, Block... blocks) {
        Set<BlockState> states = new LinkedHashSet<>();
        for (Block block : blocks) states.addAll(block.getStateDefinition().getPossibleStates());
        return register(id, ticketCount, searchDistance, states);
    }

    /** {@code register(id, ticketCount, searchDistance, states)}. */
    public static PoiType register(Identifier id, int ticketCount, int searchDistance, Iterable<BlockState> states) {
        Set<BlockState> matching = new LinkedHashSet<>();
        for (BlockState state : states) matching.add(state);
        return register(id, ticketCount, searchDistance, matching);
    }

    /** 1.18's form with an occupancy predicate, which 1.19 moved to the profession and is dropped. */
    public static PoiType register(Identifier id, int ticketCount, Predicate<?> occupied, int searchDistance, Block... blocks) {
        return register(id, ticketCount, searchDistance, blocks);
    }

    /** The same for a list of block states. */
    public static PoiType register(Identifier id, int ticketCount, Predicate<?> occupied, int searchDistance,
            Iterable<BlockState> states) {
        return register(id, ticketCount, searchDistance, states);
    }

    // Fabric API 26.4 widens PoiTypes.register, which also maps each state to the new type, as PoiHelper did.
    private static PoiType register(Identifier id, int ticketCount, int searchDistance, Set<BlockState> states) {
        ResourceKey<PoiType> key = ResourceKey.create(Registries.POINT_OF_INTEREST_TYPE, id);
        return PoiTypes.register(key, states, ticketCount, searchDistance).value();
    }
}
