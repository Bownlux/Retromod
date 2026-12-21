/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;

/** Members 26.4 kept by name and descriptor but gave a new meaning: old calls get the 26.3 meaning back. */
public final class LegacySilentRenames264 {

    static final String FLUID_PREDICATES = RebuiltApiClasses.ROOT + "minecraft/world/level/levelgen/blockpredicates/LegacyFluidPredicates264";
    static final String BLOCK_PREDICATE = "net/minecraft/world/level/levelgen/blockpredicates/BlockPredicate";
    static final String PIECES = "net/minecraft/world/level/levelgen/structure/pieces/PiecesContainer";
    static final String PIECES_READS = RebuiltApiClasses.ROOT + "minecraft/world/level/levelgen/structure/pieces/LegacyPiecesContainer264";

    private LegacySilentRenames264() {}

    /** Registers every repair; the 26.4 shim calls it outside the host-code window, since the helpers call the host's own forms. */
    public static void register(RetromodTransformer t) {
        LegacyBiomeStorage264Bridge.register(t);
        // 26.4's build answers null for no pieces and its container refuses an empty list, so old reads of the result take null as empty.
        RebuiltApiClasses.registerTree(t, PIECES_READS);
        String container = "L" + PIECES + ";";
        String[][] reads = {
            {"pieces", "()Ljava/util/List;"},
            {"isInsidePiece", "(Lnet/minecraft/core/BlockPos;)Z"},
            {"save", "(Lnet/minecraft/world/level/levelgen/structure/pieces/StructurePieceSerializationContext;)Lnet/minecraft/nbt/Tag;"},
            {"calculateBoundingBox", "()Lnet/minecraft/world/level/levelgen/structure/BoundingBox;"},
        };
        for (String[] read : reads) {
            t.registerMethodRedirect(PIECES, read[0], read[1], PIECES_READS, read[0], "(" + container + read[1].substring(1), true);
        }
        // 26.4's matchesFluids takes every state of a fluid; 26.3's matched a source fluid's source states only.
        RebuiltApiClasses.registerTree(t, FLUID_PREDICATES);
        String fluids = "[Lnet/minecraft/world/level/material/Fluid;";
        String predicate = "L" + BLOCK_PREDICATE + ";";
        for (String args : new String[] {fluids, "Lnet/minecraft/core/Directional;" + fluids}) {
            String desc = "(" + args + ")" + predicate;
            t.registerMethodRedirect(BLOCK_PREDICATE, "matchesFluids", desc, FLUID_PREDICATES, "matchesFluids", desc);
        }
    }
}
