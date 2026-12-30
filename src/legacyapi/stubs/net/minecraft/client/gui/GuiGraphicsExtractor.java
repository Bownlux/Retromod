// Compile-only stub of a 26.2 to 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.client.gui;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipPositioner;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix3x2fStack;

import java.util.List;

public class GuiGraphicsExtractor {
    public void tooltip(Font font, java.util.List<net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent> lines, int x, int y,
            net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipPositioner positioner, net.minecraft.resources.Identifier style, int linesBeforeGap) { throw new UnsupportedOperationException(); }
    public GuiGraphicsExtractor(net.minecraft.client.Minecraft minecraft, net.minecraft.client.renderer.state.gui.GuiRenderState state, int mouseX, int mouseY) {}
    public int guiWidth() { throw new UnsupportedOperationException(); }
    public int guiHeight() { throw new UnsupportedOperationException(); }
    public Matrix3x2fStack pose() { throw new UnsupportedOperationException(); }
    public void horizontalLine(int x0, int x1, int y, int col) { throw new UnsupportedOperationException(); }
    public void verticalLine(int x, int y0, int y1, int col) { throw new UnsupportedOperationException(); }
    public void fill(int x0, int y0, int x1, int y1, int col) { throw new UnsupportedOperationException(); }
    public void fill(RenderPipeline pipeline, int x0, int y0, int x1, int y1, int col) { throw new UnsupportedOperationException(); }
    public void fillGradient(int x0, int y0, int x1, int y1, int col1, int col2) { throw new UnsupportedOperationException(); }
    public void text(Font font, String text, int x, int y, int col, boolean dropShadow) { throw new UnsupportedOperationException(); }
    public void text(Font font, FormattedCharSequence text, int x, int y, int col, boolean dropShadow) { throw new UnsupportedOperationException(); }
    public void blit(Identifier texture, int x0, int y0, int x1, int y1, float u0, float u1, float v0, float v1) { throw new UnsupportedOperationException(); }
    public void blitSprite(RenderPipeline renderPipeline, Identifier location, int x, int y, int width, int height) { throw new UnsupportedOperationException(); }
    public void blitSprite(RenderPipeline renderPipeline, Identifier location, int spriteWidth, int spriteHeight, int textureX, int textureY,
            int x, int y, int width, int height) { throw new UnsupportedOperationException(); }
    public void blitSprite(RenderPipeline renderPipeline, TextureAtlasSprite sprite, int x, int y, int width, int height) { throw new UnsupportedOperationException(); }
    public void blitSprite(RenderPipeline renderPipeline, TextureAtlasSprite sprite, int x, int y, int width, int height, int color) { throw new UnsupportedOperationException(); }
    public void item(ItemStack itemStack, int x, int y, int seed) { throw new UnsupportedOperationException(); }
    public void setTooltipForNextFrame(Font font, List<FormattedCharSequence> tooltip, ClientTooltipPositioner positioner, int xo, int yo,
            boolean replaceExisting) { throw new UnsupportedOperationException(); }
    public void setTooltipForNextFrame(net.minecraft.network.chat.Component text, int x, int y) { throw new UnsupportedOperationException(); }
    public void setTooltipForNextFrame(List<FormattedCharSequence> lines, int x, int y) { throw new UnsupportedOperationException(); }
    public void setComponentTooltipForNextFrame(Font font, List<net.minecraft.network.chat.Component> lines, int x, int y) { throw new UnsupportedOperationException(); }
    public void blit(RenderPipeline pipeline, Identifier texture, int x, int y, float u, float v, int width, int height, int uWidth, int vHeight, int textureWidth, int textureHeight) { throw new UnsupportedOperationException(); }
    public void setTooltipForNextFrame(Font font, net.minecraft.world.item.ItemStack stack, int x, int y) { throw new UnsupportedOperationException(); }
    // 26.4 hands out the mouse and the frame's timing that 26.3 passed to each render call.
    public int mouseX() { throw new UnsupportedOperationException(); }
    public int mouseY() { throw new UnsupportedOperationException(); }
    public float partialTicks() { throw new UnsupportedOperationException(); }
    public net.minecraft.client.DeltaTracker deltaTracker() { throw new UnsupportedOperationException(); }
    // 26.4 takes a GuiPipeline where 26.3 took a RenderPipeline.
    public void blit(GuiPipeline pipeline, Identifier texture, int a, int b, float c, float d, int e, int f, int g, int h) { throw new UnsupportedOperationException(); }
    public void blit(GuiPipeline pipeline, Identifier texture, int a, int b, float c, float d, int e, int f, int g, int h, int i) { throw new UnsupportedOperationException(); }
    public void blit(GuiPipeline pipeline, Identifier texture, int a, int b, float c, float d, int e, int f, int g, int h, int i, int j) { throw new UnsupportedOperationException(); }
    public void blit(GuiPipeline pipeline, Identifier texture, int a, int b, float c, float d, int e, int f, int g, int h, int i, int j, int k) { throw new UnsupportedOperationException(); }
    public void blitSprite(GuiPipeline pipeline, TextureAtlasSprite sprite, int a, int b, int c, int d) { throw new UnsupportedOperationException(); }
    public void blitSprite(GuiPipeline pipeline, TextureAtlasSprite sprite, int a, int b, int c, int d, int e) { throw new UnsupportedOperationException(); }
    public void blitSprite(GuiPipeline pipeline, Identifier sprite, int a, int b, int c, int d) { throw new UnsupportedOperationException(); }
    public void blitSprite(GuiPipeline pipeline, Identifier sprite, int a, int b, int c, int d, float e) { throw new UnsupportedOperationException(); }
    public void blitSprite(GuiPipeline pipeline, Identifier sprite, int a, int b, int c, int d, int e) { throw new UnsupportedOperationException(); }
    public void blitSprite(GuiPipeline pipeline, Identifier sprite, int a, int b, int c, int d, int e, int f, int g, int h) { throw new UnsupportedOperationException(); }
    public void blitSprite(GuiPipeline pipeline, Identifier sprite, int a, int b, int c, int d, int e, int f, int g, int h, int i) { throw new UnsupportedOperationException(); }
    public void fill(GuiPipeline pipeline, int a, int b, int c, int d, int e) { throw new UnsupportedOperationException(); }
    public void fill(GuiPipeline pipeline, net.minecraft.client.gui.render.TextureSetup setup, int a, int b, int c, int d) { throw new UnsupportedOperationException(); }
    public void setTooltipForNextFrame(Font font, List<net.minecraft.network.chat.Component> lines,
            java.util.Optional<net.minecraft.world.inventory.tooltip.TooltipComponent> image, int x, int y, Identifier style) {
        throw new UnsupportedOperationException();
    }
}
