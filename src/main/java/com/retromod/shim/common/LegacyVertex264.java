/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;

/** Keeps 26.3 quad colors, mesh sorts and draw state formats working on 26.4, which reshaped all three. */
final class LegacyVertex264 {

    static final String QUADS_HELPER = RebuiltApiClasses.ROOT + "minecraft/client/renderer/LegacyQuadInstances";
    static final String MESH_HELPER = RebuiltApiClasses.ROOT + "minecraft/client/renderer/LegacyMeshes";
    static final String QUAD = "com/mojang/blaze3d/vertex/QuadInstance";
    static final String MESH = "com/mojang/blaze3d/vertex/MeshData";
    static final String DRAW_STATE = MESH + "$DrawState";
    static final String BUILDER = "com/mojang/blaze3d/vertex/BufferBuilder";
    static final String FORMAT = "Lcom/mojang/blaze3d/vertex/VertexFormat;";
    static final String FIRST_HOST = "26.4";
    // A call compiled against 26.3 names the moved format class; after the move back it names the restored one.
    private static final String[] FORMATS = {"Lcom/mojang/renderpearl/api/vertex/VertexFormat;", FORMAT};
    private static final String PEARL = "Lcom/mojang/renderpearl/api/pipeline/";

    private LegacyVertex264() {}

    static void register(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, QUADS_HELPER);
        RebuiltApiClasses.registerTree(t, MESH_HELPER);
        registerQuadColors(t);
        registerMeshes(t);
    }

    // 26.4 keeps one color per quad and a brightness per vertex, where 26.3 kept a color per vertex.
    private static void registerQuadColors(RetromodTransformer t) {
        String quad = "L" + QUAD + ";";
        t.registerMethodRedirect(QUAD, "getColor", "(I)I", QUADS_HELPER, "getColor", "(" + quad + "I)I", true);
        t.registerMethodRedirect(QUAD, "setColor", "(II)V", QUADS_HELPER, "setColor", "(" + quad + "II)V", true);
        t.registerMethodRedirect(QUAD, "multiplyColor", "(I)V", QUADS_HELPER, "multiplyColor", "(" + quad + "I)V", true);
        t.registerMethodRedirect(QUAD, "scaleColor", "(F)V", QUADS_HELPER, "scaleColor", "(" + quad + "F)V", true);
        // 26.4 kept setColor(int) but stopped it resetting each vertex, so only mods built before it take the old meaning.
        t.registerMethodRedirect(QUAD, "setColor", "(I)V", QUADS_HELPER, "setColor", "(" + quad + "I)V", true);
        t.limitRedirectToModsBefore(QUAD, "setColor", "(I)V", FIRST_HOST);
    }

    // 26.4's draw state lost its format, and its sort only reads terrain's per-face data.
    private static void registerMeshes(RetromodTransformer t) {
        String mesh = "L" + MESH + ";";
        String drawState = "L" + DRAW_STATE + ";";
        String buffer = "Lcom/mojang/blaze3d/vertex/ByteBufferBuilder;";
        String sorting = "Lcom/mojang/blaze3d/vertex/VertexSorting;";
        String sortState = "L" + MESH + "$SortState;";
        t.registerMethodRedirect(MESH, "sortQuads", "(" + buffer + sorting + ")" + sortState, MESH_HELPER, "sortQuads",
                "(" + mesh + buffer + sorting + ")" + sortState, true);
        // An old builder's mesh remembers its format, which the sort and format() read back.
        for (String build : new String[] {"build", "buildOrThrow"}) {
            t.registerMethodRedirect(BUILDER, build, "()" + mesh, MESH_HELPER, build, "(L" + BUILDER + ";)" + mesh, true);
            t.limitRedirectToModsBefore(BUILDER, build, "()" + mesh, FIRST_HOST);
        }
        String tail = "II" + PEARL + "PrimitiveTopology;" + PEARL + "IndexType;";
        for (String format : FORMATS) {
            t.registerMethodRedirect(DRAW_STATE, "format", "()" + format, MESH_HELPER, "format", "(" + drawState + ")" + FORMAT, true);
            t.registerConstructorRedirect(DRAW_STATE, "(" + format + tail + ")V", MESH_HELPER, "drawState",
                    "(" + FORMAT + tail + ")" + drawState);
        }
    }
}
