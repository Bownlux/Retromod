/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.fabric.api.client.renderer.v1.Renderer;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.Mesh;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.MeshView;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.MutableMesh;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadView;
import net.fabricmc.fabric.api.client.renderer.v1.render.FabricOrderedSubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.resources.model.geometry.ItemQuads;
import net.minecraft.world.item.ItemDisplayContext;

/** Fabric renderer calls of 26.1 to 26.3 that 26.4 removed or retyped, served through the members 26.4 kept. */
public final class LegacyRenderer264Calls {

    private LegacyRenderer264Calls() {}

    /** {@code quad.buffer(overlay, consumer)}: 26.4 kept only the form with a pose, and an identity pose writes the same vertices. */
    public static void buffer(QuadView quad, int overlay, VertexConsumer consumer) {
        quad.buffer(overlay, new PoseStack().last(), consumer);
    }

    /** {@code collector.submitItem(..., mesh, foilType)} with a mesh view, where 26.4 takes an immutable mesh. */
    public static void submitItem(FabricOrderedSubmitNodeCollector collector, PoseStack poseStack, ItemDisplayContext displayContext,
            int light, int overlay, int outlineColor, int[] tintLayers, ItemQuads quads, MeshView mesh,
            ItemStackRenderState.FoilType foilType) {
        collector.submitItem(poseStack, displayContext, light, overlay, outlineColor, tintLayers, quads, immutable(mesh), foilType);
    }

    // A view that is already a mesh passes as it is; any other, such as a mutable mesh, is copied into one.
    private static Mesh immutable(MeshView view) {
        if (view == null || view instanceof Mesh) return (Mesh) view;
        MutableMesh copy = Renderer.get().mutableMesh();
        view.outputTo(copy.emitter());
        return copy.immutableCopy();
    }
}
