// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.client.renderer.state.gui;

import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import org.joml.Matrix3x2fc;

public final class ColoredRectangleRenderState implements GuiElementRenderState {
    public ColoredRectangleRenderState(GuiPipeline pipeline, TextureSetup textures, Matrix3x2fc pose, int x0, int y0, int x1, int y1,
            int color0, int color1, ScreenRectangle scissor) {
        throw new UnsupportedOperationException();
    }
    public ColoredRectangleRenderState(GuiPipeline pipeline, TextureSetup textures, Matrix3x2fc pose, int x0, int y0, int x1, int y1,
            int color0, int color1, ScreenRectangle scissor, ScreenRectangle bounds) {
        throw new UnsupportedOperationException();
    }
    public GuiPipeline pipeline() { throw new UnsupportedOperationException(); }
}
