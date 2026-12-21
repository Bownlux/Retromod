package net.fabricmc.fabric.api.client.rendering.v1.level;

import com.mojang.blaze3d.vertex.PoseStack;

/** The 26.4 submit context, which took over the pose stack of the 26.3 level context. */
public interface LevelSubmitContext extends AbstractLevelRenderContext {
    PoseStack poseStack();
}
