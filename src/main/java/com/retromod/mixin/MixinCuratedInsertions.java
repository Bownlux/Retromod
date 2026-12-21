/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import org.objectweb.asm.Type;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** Calls that gained a parameter of a type they already took, with which parameters are new, read from both hosts' code. */
final class MixinCuratedInsertions {

    /** One call's growth: the new parameters go in at old-argument positions, as {@code insertRawParams} takes them. */
    record Growth(String owner, String name, String oldDesc, String newDesc, List<MixinHandlerResignature.ParamInsert> inserts) {}

    private static final String CHUNK_SECTIONS = "net/minecraft/client/renderer/chunk/ChunkSectionsToRender";
    private static final String RENDER_GROUP_26_3 = "(Lnet/minecraft/client/renderer/chunk/ChunkSectionLayerGroup;"
            + "Lcom/mojang/renderpearl/api/commands/RenderPass;Lcom/mojang/renderpearl/api/textures/GpuSampler;"
            + "Lcom/mojang/renderpearl/api/textures/GpuTextureView;Z)V";
    private static final String IMPROVED_FOG = "Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender$ImprovedFogTextures;";

    // 26.4's renderGroup takes the fog textures before 26.3's flag and a second flag after it. Both hosts' LevelRenderer pass
    // renderWireframeTerrain right after the texture view, and 26.4 hands its first flag on as the terrain pipeline's
    // wireframe switch, as 26.3's chose the wireframe pipelines; the second becomes the water mask check.
    private static final List<Growth> GROWTHS = List.of(
            growth(CHUNK_SECTIONS, "renderGroup", RENDER_GROUP_26_3,
                    new MixinHandlerResignature.ParamInsert(4, IMPROVED_FOG),
                    new MixinHandlerResignature.ParamInsert(5, "Z")));

    private MixinCuratedInsertions() {}

    /** The curated growth of {@code owner.name oldDesc}, or null when none is listed. */
    static Growth find(String owner, String name, String oldDesc) {
        for (Growth growth : GROWTHS) {
            if (growth.owner().equals(owner) && growth.name().equals(name) && growth.oldDesc().equals(oldDesc)) return growth;
        }
        return null;
    }

    /** Builds an entry whose new descriptor is the old one with the inserts, so the two cannot disagree. */
    private static Growth growth(String owner, String name, String oldDesc, MixinHandlerResignature.ParamInsert... inserts) {
        List<MixinHandlerResignature.ParamInsert> sorted = new ArrayList<>(Arrays.asList(inserts));
        sorted.sort(Comparator.comparingInt(MixinHandlerResignature.ParamInsert::paramIndex));
        List<Type> args = new ArrayList<>(Arrays.asList(Type.getArgumentTypes(oldDesc)));
        // From the last insert back, so each earlier position still counts old arguments.
        for (int k = sorted.size() - 1; k >= 0; k--) {
            args.add(sorted.get(k).paramIndex(), Type.getType(sorted.get(k).typeDescriptor()));
        }
        String newDesc = Type.getMethodDescriptor(Type.getReturnType(oldDesc), args.toArray(new Type[0]));
        return new Growth(owner, name, oldDesc, newDesc, List.copyOf(sorted));
    }
}
