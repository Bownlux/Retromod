/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.content;

import com.retromod.loaderapi.fabric.v26.HostEvents;
import com.retromod.loaderapi.fabric.v26.HostLink.Member;

/** The old mining level API v1 {@code MiningLevelManager} on 26.x, read from the same block tags. */
public final class LegacyMiningLevels {

    // Fabric API's behavior, written fresh: vanilla's stone, iron and diamond tool tags stand for
    // levels 1 to 3, and fabric:needs_tool_level_N for any other level.

    private static final String TAG_KEY = "net/minecraft/tags/TagKey";
    private static final String BLOCK_TAGS = "net/minecraft/tags/BlockTags";
    private static final String IDENTIFIER = "net/minecraft/resources/Identifier";
    private static final String RESOURCE_KEY = "net/minecraft/resources/ResourceKey";
    static final Member NEEDS_STONE = new Member(BLOCK_TAGS, "NEEDS_STONE_TOOL", "L" + TAG_KEY + ";", true);
    static final Member NEEDS_IRON = new Member(BLOCK_TAGS, "NEEDS_IRON_TOOL", "L" + TAG_KEY + ";", true);
    static final Member NEEDS_DIAMOND = new Member(BLOCK_TAGS, "NEEDS_DIAMOND_TOOL", "L" + TAG_KEY + ";", true);
    static final Member BLOCK_REGISTRY = new Member("net/minecraft/core/registries/Registries", "BLOCK",
            "L" + RESOURCE_KEY + ";", true);
    static final Member CREATE_TAG = Member.staticMethod(TAG_KEY, "create",
            "(L" + RESOURCE_KEY + ";L" + IDENTIFIER + ";)L" + TAG_KEY + ";");
    static final Member ID = Member.staticMethod(IDENTIFIER, "fromNamespaceAndPath",
            "(Ljava/lang/String;Ljava/lang/String;)L" + IDENTIFIER + ";");
    static final Member TYPE_HOLDER = Member.virtual("net/minecraft/world/level/block/state/BlockBehaviour$BlockStateBase",
            "typeHolder", "()Lnet/minecraft/core/Holder;");
    static final Member HOLDER_IS = Member.virtual("net/minecraft/core/Holder", "is", "(L" + TAG_KEY + ";)Z");

    // Fabric's levels: -1 needs no tool, 0 wood, 1 stone, 2 iron, 3 diamond, 4 netherite.
    private static final int NO_TOOL = -1;
    // The highest fabric:needs_tool_level_N tag checked; the old API scanned every tag the game had.
    static final int HIGHEST_CHECKED_LEVEL = 10;

    // A tag reload changes which blocks a tag holds, never the tag key, so the keys are built once.
    private static volatile Keys keys;

    private record Keys(Object[] fabric, Object stone, Object iron, Object diamond) {}

    private LegacyMiningLevels() {}

    /** Old {@code getBlockTag(int)}: the block tag of blocks that need at least that tool level. */
    public static Object getBlockTag(int level) {
        if (level <= 0) {
            throw new IllegalArgumentException("Mining level " + level + " has no block tag.");
        }
        Keys tags = keys();
        return switch (level) {
            case 1 -> tags.stone();
            case 2 -> tags.iron();
            case 3 -> tags.diamond();
            default -> level <= HIGHEST_CHECKED_LEVEL ? tags.fabric()[level] : fabricTag(level);
        };
    }

    /** Old {@code getRequiredMiningLevel(BlockState)}: the highest level whose tag holds the block, or -1. */
    public static int getRequiredMiningLevel(Object state) {
        Object block = HostEvents.call(TYPE_HOLDER, state);
        Keys tags = keys();
        int level = NO_TOOL;
        for (int candidate = 0; candidate <= HIGHEST_CHECKED_LEVEL; candidate++) {
            if (has(block, tags.fabric()[candidate])) level = candidate;
        }
        // The vanilla tags count as levels 1 to 3, as they did in the old API.
        if (has(block, tags.diamond())) return Math.max(level, 3);
        if (has(block, tags.iron())) return Math.max(level, 2);
        if (has(block, tags.stone())) return Math.max(level, 1);
        return level;
    }

    private static Keys keys() {
        Keys built = keys;
        if (built == null) {
            Object[] fabric = new Object[HIGHEST_CHECKED_LEVEL + 1];
            for (int level = 0; level <= HIGHEST_CHECKED_LEVEL; level++) fabric[level] = fabricTag(level);
            built = new Keys(fabric, HostEvents.call(NEEDS_STONE), HostEvents.call(NEEDS_IRON),
                    HostEvents.call(NEEDS_DIAMOND));
            keys = built;
        }
        return built;
    }

    private static Object fabricTag(int level) {
        Object id = HostEvents.call(ID, "fabric", "needs_tool_level_" + level);
        return HostEvents.call(CREATE_TAG, HostEvents.call(BLOCK_REGISTRY), id);
    }

    private static boolean has(Object block, Object tag) {
        return (Boolean) HostEvents.call(HOLDER_IS, block, tag);
    }
}
