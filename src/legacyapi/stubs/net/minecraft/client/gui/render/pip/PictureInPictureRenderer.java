// Compile-only stub of a 26.2 and 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.client.gui.render.pip;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;

public abstract class PictureInPictureRenderer<T extends PictureInPictureRenderState> implements AutoCloseable {
    public PictureInPictureRenderer() {}
    public void prepare(T state, net.minecraft.client.renderer.state.gui.GuiRenderState gui,
            net.minecraft.client.renderer.feature.FeatureRenderDispatcher dispatcher, int scale) {}
    protected abstract void renderToTexture(T state, PoseStack poseStack, SubmitNodeCollector collector);
    public abstract Class<T> getRenderStateClass();
    protected abstract String getTextureLabel();
    public void close() {}
}
