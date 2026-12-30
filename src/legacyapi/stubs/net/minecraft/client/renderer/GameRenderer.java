// Compile-only stub of a 26.2 host type for src/legacyapi; never packaged.
package net.minecraft.client.renderer;

import net.minecraft.client.Camera;
import net.minecraft.client.renderer.state.GameRenderState;

public class GameRenderer {
    private GameRenderer() {}

    public com.mojang.blaze3d.pipeline.RenderTarget mainRenderTarget() { throw new UnsupportedOperationException(); }
    public Camera mainCamera() { throw new UnsupportedOperationException(); }

    public GameRenderState gameRenderState() { throw new UnsupportedOperationException(); }
    public net.minecraft.client.renderer.feature.FeatureRenderDispatcher featureRenderDispatcher() { throw new UnsupportedOperationException(); }
    public com.mojang.blaze3d.platform.Lighting lighting() { throw new UnsupportedOperationException(); }
    // 1.21.11 and 26.1 name it this way.
    public com.mojang.blaze3d.platform.Lighting getLighting() { throw new UnsupportedOperationException(); }
}
