/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.level.levelgen.structure.pieces;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;

import java.util.List;

/** Old reads of a structure's pieces that treat 26.4's null "no pieces" container as 26.3's empty one. */
public final class LegacyPiecesContainer264 {

    private LegacyPiecesContainer264() {}

    /** {@code container.pieces()}: no pieces for a builder that had none. */
    public static List<?> pieces(PiecesContainer container) {
        return container == null ? List.of() : container.pieces();
    }

    /** {@code container.isInsidePiece(pos)}: no piece holds a position when there are none. */
    public static boolean isInsidePiece(PiecesContainer container, BlockPos pos) {
        return container != null && container.isInsidePiece(pos);
    }

    /** {@code container.save(context)}: an empty list for no pieces, as 26.3 saved an empty container. */
    public static Tag save(PiecesContainer container, StructurePieceSerializationContext context) {
        return container == null ? new ListTag() : container.save(context);
    }

    /** {@code container.calculateBoundingBox()}: 26.3 refused an empty container with this exception type, not a null pointer. */
    public static BoundingBox calculateBoundingBox(PiecesContainer container) {
        if (container == null) throw new IllegalStateException("A structure with no pieces has no bounding box");
        return container.calculateBoundingBox();
    }
}
