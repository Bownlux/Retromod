// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.client.renderer.state.gui;

import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fc;

public final class BlitRenderState implements GuiElementRenderState {
    public BlitRenderState(GuiPipeline pipeline, TextureSetup textures, Matrix3x2f pose, int x0, int y0, int x1, int y1, float u0,
            float u1, float v0, float v1, int color, ScreenRectangle scissor) {
        throw new UnsupportedOperationException();
    }
    public BlitRenderState(GuiPipeline pipeline, TextureSetup textures, Matrix3x2fc pose, int x0, int y0, int x1, int y1, float u0,
            float u1, float v0, float v1, int color, ScreenRectangle scissor, ScreenRectangle bounds) {
        throw new UnsupportedOperationException();
    }
    public GuiPipeline pipeline() { throw new UnsupportedOperationException(); }
}
