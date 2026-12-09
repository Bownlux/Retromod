// Compile-only stub of a 1.20 to 1.21.1 and 1.21.11 host type for src/legacyapi; never packaged.
package net.minecraft.client.gui;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.ItemStack;

public class GuiGraphics {
    // 1.20 to 1.21.1 shape, down to the next comment.
    public GuiGraphics(Minecraft minecraft, MultiBufferSource.BufferSource buffers) { throw new UnsupportedOperationException(); }
    public PoseStack pose() { throw new UnsupportedOperationException(); }
    public void flush() { throw new UnsupportedOperationException(); }
    public void hLine(int minX, int maxX, int y, int color) { throw new UnsupportedOperationException(); }
    public void vLine(int x, int minY, int maxY, int color) { throw new UnsupportedOperationException(); }
    public void fill(int minX, int minY, int maxX, int maxY, int color) { throw new UnsupportedOperationException(); }
    public void fillGradient(int minX, int minY, int maxX, int maxY, int z, int colorFrom, int colorTo) { throw new UnsupportedOperationException(); }
    public void drawCenteredString(Font font, String text, int x, int y, int color) { throw new UnsupportedOperationException(); }
    public void drawCenteredString(Font font, Component text, int x, int y, int color) { throw new UnsupportedOperationException(); }
    public void drawCenteredString(Font font, FormattedCharSequence text, int x, int y, int color) { throw new UnsupportedOperationException(); }
    public int drawString(Font font, String text, int x, int y, int color, boolean shadow) { throw new UnsupportedOperationException(); }
    public int drawString(Font font, FormattedCharSequence text, int x, int y, int color, boolean shadow) { throw new UnsupportedOperationException(); }
    public void drawWordWrap(Font font, FormattedText text, int x, int y, int width, int color) { throw new UnsupportedOperationException(); }
    public void blit(int x, int y, int z, int width, int height, TextureAtlasSprite sprite) { throw new UnsupportedOperationException(); }
    public void blit(ResourceLocation texture, int x, int y, int z, float u, float v, int width, int height, int textureWidth,
            int textureHeight) { throw new UnsupportedOperationException(); }
    public void blit(ResourceLocation texture, int x, int y, int width, int height, float u, float v, int uWidth, int vHeight,
            int textureWidth, int textureHeight) { throw new UnsupportedOperationException(); }
    public void renderItem(ItemStack stack, int x, int y) { throw new UnsupportedOperationException(); }
    public void renderItem(ItemStack stack, int x, int y, int seed) { throw new UnsupportedOperationException(); }
    public void renderItem(ItemStack stack, int x, int y, int seed, int guiOffset) { throw new UnsupportedOperationException(); }
    public void renderItem(LivingEntity entity, ItemStack stack, int x, int y, int seed) { throw new UnsupportedOperationException(); }
    public void renderFakeItem(ItemStack stack, int x, int y) { throw new UnsupportedOperationException(); }
    public void renderItemDecorations(Font font, ItemStack stack, int x, int y) { throw new UnsupportedOperationException(); }
    public void renderItemDecorations(Font font, ItemStack stack, int x, int y, String text) { throw new UnsupportedOperationException(); }
    public void renderTooltip(Font font, ItemStack stack, int x, int y) { throw new UnsupportedOperationException(); }
    public void renderTooltip(Font font, List<Component> lines, Optional<TooltipComponent> image, int x, int y) { throw new UnsupportedOperationException(); }
    public void renderTooltip(Font font, Component line, int x, int y) { throw new UnsupportedOperationException(); }
    public void renderComponentTooltip(Font font, List<Component> lines, int x, int y) { throw new UnsupportedOperationException(); }
    public void renderTooltip(Font font, List<? extends FormattedCharSequence> lines, int x, int y) { throw new UnsupportedOperationException(); }
    public void renderComponentHoverEffect(Font font, Style style, int x, int y) { throw new UnsupportedOperationException(); }
    // 1.20 to 1.21.1 shape; 1.20.2 to 1.21.1 for the callers before this change.
    public void blit(ResourceLocation texture, int x, int y, int u, int v, int width, int height) { throw new UnsupportedOperationException(); }
    // 1.21.11 shape.
    public void blit(RenderPipeline pipeline, Identifier texture, int x, int y, float u, float v, int width, int height, int uWidth, int vHeight,
            int textureWidth, int textureHeight) { throw new UnsupportedOperationException(); }
}
