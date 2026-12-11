// Compile-only stub of a Fabric API 26.4 host type for src/legacyapi; never packaged.
package net.fabricmc.fabric.api.client.renderer.v1.render;

import com.mojang.blaze3d.vertex.PoseStack;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.Mesh;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.resources.model.geometry.ItemQuads;
import net.minecraft.world.item.ItemDisplayContext;

public interface FabricOrderedSubmitNodeCollector {
    // 26.4's form; 26.1 to 26.3 took a MeshView here.
    default void submitItem(PoseStack poseStack, ItemDisplayContext displayContext, int light, int overlay, int outlineColor,
            int[] tintLayers, ItemQuads quads, Mesh mesh, ItemStackRenderState.FoilType foilType) {
        throw new UnsupportedOperationException();
    }
}
