/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.gui;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.retromod.shim.common.embedded.LegacyLog;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.client.gui.screens.recipebook.RecipeBookComponent;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.ItemStack;

/** GUI drawing that mods for 1.19.4 and older did with a pose stack, done through the frame's GuiGraphics on 1.20 to 1.21.1. */
public final class LegacyPoseGraphics {

    // The last pose stacks handed to old code, each with the GuiGraphics that owns it. Few and strong, so no frame leaks.
    private static final int SLOTS = 8;
    private static final PoseStack[] POSES = new PoseStack[SLOTS];
    private static final GuiGraphics[] GRAPHICS = new GuiGraphics[SLOTS];
    private static int nextSlot;
    private static PoseStack current;

    // Old methods that failed once, as "class name method", which are not called again.
    private static final Set<String> FAILED = ConcurrentHashMap.newKeySet();
    // Host super calls under a bridged method that failed to link, as "class name method", said once each.
    private static final Set<String> SUPER_FAILED = ConcurrentHashMap.newKeySet();

    // The texture the next old blit draws, set where the old code bound it.
    private static volatile ResourceLocation texture;
    // The old per-object blit offset, kept outside the object so its class keeps its layout.
    private static final Map<Object, Integer> BLIT_OFFSETS = Collections.synchronizedMap(new WeakHashMap<>());
    private static volatile float itemBlitOffset;

    // The mouse and frame time of the old render in progress, for host calls the old code made without them.
    private static int mouseX;
    private static int mouseY;
    private static float partialTick;
    // From 1.20.2 the host's render draws a background itself, which an old screen drew only when it asked for one.
    private static Object explicitBackground;
    // The frame each screen last drew its asked-for background in.
    private static final Map<Object, GuiGraphics> BACKGROUND_FRAMES = Collections.synchronizedMap(new WeakHashMap<>());

    private LegacyPoseGraphics() {}

    // ---- pose stacks and failures ----------------------------------------------------------

    /** The frame's pose stack for old code, remembered with its GuiGraphics so later old draws find it. */
    public static PoseStack poseFor(GuiGraphics graphics) {
        PoseStack pose = graphics.pose();
        remember(pose, graphics);
        return pose;
    }

    /** The pose stack for an old screen's own render, with the mouse and frame time its other old calls lack. */
    public static PoseStack beginRender(Object screen, GuiGraphics graphics, int x, int y, float delta) {
        mouseX = x;
        mouseY = y;
        partialTick = delta;
        return poseFor(graphics);
    }

    /** The GuiGraphics behind a pose stack handed out here, or null for one from elsewhere. */
    public static synchronized GuiGraphics graphicsOf(PoseStack pose) {
        if (pose == null) return null;
        for (int i = 0; i < SLOTS; i++) {
            if (POSES[i] == pose) return GRAPHICS[i];
        }
        return null;
    }

    private static synchronized void remember(PoseStack pose, GuiGraphics graphics) {
        current = pose;
        for (int i = 0; i < SLOTS; i++) {
            if (POSES[i] == pose) {
                GRAPHICS[i] = graphics;
                return;
            }
        }
        POSES[nextSlot] = pose;
        GRAPHICS[nextSlot] = graphics;
        nextSlot = (nextSlot + 1) % SLOTS;
    }

    /** The pose stack handed out last, for old calls that name none; null before any. */
    public static synchronized PoseStack currentPose() {
        return current;
    }

    /** Whether the old method still runs for this object's class; it stops after it failed once. */
    public static boolean runsOld(Object owner, String method) {
        return !FAILED.contains(owner.getClass().getName() + " " + method);
    }

    /** What an old method starts from: the pose stack's top, the tint, and whether the shared builder was mid-batch. */
    static final class Mark {
        final Object top;
        final float[] tint;
        final boolean building;

        Mark(Object top, float[] tint, boolean building) {
            this.top = top;
            this.tint = tint;
            this.building = building;
        }
    }

    /** The top of the pose stack and the tint before an old method runs, so a failure can put both back. */
    public static Object mark(PoseStack pose) {
        return mark(pose, false);
    }

    /** The same, with whether the shared builder was already mid-batch, which the guard of hosts before 1.21 asks. */
    public static Object mark(PoseStack pose, boolean building) {
        // The host hands out its live color array, so the mark keeps a copy.
        return new Mark(pose == null ? null : pose.last(), RenderSystem.getShaderColor().clone(), building);
    }

    /** Whether the shared builder was mid-batch before the old method ran, so the batch is not the old method's. */
    public static boolean wasBuilding(Object mark) {
        return mark instanceof Mark before && before.building;
    }

    /** An old method that threw: its pushes and tint are undone, and its class stops calling it, said once. */
    public static void oldFailed(Object owner, String method, Throwable failure, PoseStack pose, Object mark) {
        Mark before = mark instanceof Mark found ? found : null;
        if (pose != null && before != null && before.top != null) {
            // Pop until the top is the one from before the call; a stack the old code emptied stops at its base.
            for (int i = 0; i < 64 && pose.last() != before.top && !pose.clear(); i++) pose.popPose();
        }
        // The tint the old method started with, which a parent may have set for its children.
        float[] tint = before != null ? before.tint : new float[] {1.0F, 1.0F, 1.0F, 1.0F};
        RenderSystem.setShaderColor(tint[0], tint[1], tint[2], tint[3]);
        String className = owner.getClass().getName();
        if (FAILED.add(className + " " + method)) {
            int descriptor = method.indexOf('(');
            String name = descriptor < 0 ? method : method.substring(0, descriptor);
            LegacyLog.warn("The old GUI code " + className + "." + name + " failed (" + failure + "), so Retromod "
                    + "stops calling it and the game draws its own version of it instead.");
        }
    }

    /** A batch an old method left open that the host's guard could not end, which the game's next draw may still trip on. */
    public static void batchNotEnded(Object owner, Throwable failure) {
        LegacyLog.warn("Retromod could not end the batch the old GUI code " + owner.getClass().getName() + " left open ("
                + failure + ").");
    }

    /** A host super call under a bridged method that failed to link: the frame goes on without it, said once. */
    public static void superFailed(Object owner, String method, Throwable failure) {
        String className = owner.getClass().getName();
        if (SUPER_FAILED.add(className + " " + method)) {
            LegacyLog.warn("The game's own " + method + " under the old GUI code of " + className + " failed (" + failure
                    + "), so the frame goes on without it. Later failures there are not logged again.");
        }
    }

    /** Whether the old code asked this screen for its background just now, rather than the host's own render. */
    public static boolean inExplicitBackground(Object screen) {
        return explicitBackground == screen;
    }

    /** Whether the screen already drew its asked-for background into this frame. */
    public static boolean drewBackground(Object screen, GuiGraphics graphics) {
        return graphics != null && BACKGROUND_FRAMES.get(screen) == graphics;
    }

    /** Records that the old code drew the screen's background into this frame. */
    public static void markBackground(Object screen, GuiGraphics graphics) {
        if (graphics != null) BACKGROUND_FRAMES.put(screen, graphics);
    }

    /** Marks the old code's own background call in progress, which the screen's background method lets through. */
    public static void beginExplicitBackground(Object screen) {
        explicitBackground = screen;
    }

    /** Ends the old code's own background call and records the frame it drew into. */
    public static void endExplicitBackground(Object screen, GuiGraphics graphics) {
        if (explicitBackground == screen) explicitBackground = null;
        markBackground(screen, graphics);
    }

    /** The mouse x of the old render in progress. */
    public static int mouseX() {
        return mouseX;
    }

    /** The mouse y of the old render in progress. */
    public static int mouseY() {
        return mouseY;
    }

    /** The frame time of the old render in progress. */
    public static float partialTick() {
        return partialTick;
    }

    // ---- where a draw goes -----------------------------------------------------------------

    /** The GuiGraphics a draw on this pose stack goes to; a new one with the pose stack's transform for one from elsewhere. */
    public static GuiGraphics begin(PoseStack pose) {
        GuiGraphics known = graphicsOf(pose);
        if (known != null) return known;
        GuiGraphics fresh = fresh();
        if (pose != null) fresh.pose().last().pose().set(pose.last().pose());
        return fresh;
    }

    /** Draws a GuiGraphics made for one draw right away; the frame's own draws as it always does. */
    public static void end(PoseStack pose, GuiGraphics graphics) {
        if (graphicsOf(pose) != graphics) graphics.flush();
    }

    private static GuiGraphics fresh() {
        Minecraft minecraft = Minecraft.getInstance();
        return new GuiGraphics(minecraft, minecraft.renderBuffers().bufferSource());
    }

    /** The item renderer an old tooltip image draws with. */
    public static ItemRenderer itemRenderer() {
        return Minecraft.getInstance().getItemRenderer();
    }

    // ---- texture, tint and offsets ---------------------------------------------------------

    /** {@code RenderSystem.setShaderTexture(unit, id)}: the next old blit draws this texture. */
    public static void setShaderTexture(int unit, ResourceLocation id) {
        if (unit == 0) texture = id;
        RenderSystem.setShaderTexture(unit, id);
    }

    /** {@code textureManager.bindForSetup(id)}, which old GUI code used to pick the next blit's texture. */
    public static void bindForSetup(TextureManager manager, ResourceLocation id) {
        texture = id;
        manager.bindForSetup(id);
    }

    /** {@code textureManager.bind(id)}, the 1.16 form of the same. */
    public static void bindTexture(Object manager, ResourceLocation id) {
        texture = id;
        RenderSystem.setShaderTexture(0, id);
    }

    /** {@code RenderSystem.color4f}, the 1.16 tint. */
    public static void color4f(float red, float green, float blue, float alpha) {
        RenderSystem.setShaderColor(red, green, blue, alpha);
    }

    /** The old {@code getBlitOffset()}. */
    public static int getBlitOffset(Object owner) {
        Integer offset = BLIT_OFFSETS.get(owner);
        return offset == null ? 0 : offset;
    }

    /** The old {@code setBlitOffset(offset)}. */
    public static void setBlitOffset(Object owner, int offset) {
        if (offset == 0) BLIT_OFFSETS.remove(owner);
        else BLIT_OFFSETS.put(owner, offset);
    }

    /** The old {@code itemRenderer.blitOffset} read. */
    public static float itemBlitOffset(Object itemRenderer) {
        return itemBlitOffset;
    }

    /** The old {@code itemRenderer.blitOffset} write: later old item draws sit that much higher. */
    public static void setItemBlitOffset(Object itemRenderer, float offset) {
        itemBlitOffset = offset;
    }

    // ---- GuiComponent draws ----------------------------------------------------------------

    /** The instance {@code blit(pose, x, y, u, v, width, height)} on a 256 by 256 texture at the receiver's offset. */
    public static void blitInstance(Object receiver, PoseStack pose, int x, int y, int u, int v, int width, int height) {
        blit(pose, x, y, getBlitOffset(receiver), u, v, width, height, 256, 256);
    }

    /** {@code blit(pose, x, y, z, u, v, width, height, textureHeight, textureWidth)}. */
    public static void blit(PoseStack pose, int x, int y, int z, float u, float v, int width, int height,
            int textureHeight, int textureWidth) {
        ResourceLocation id = texture;
        if (id == null) return;
        GuiGraphics graphics = begin(pose);
        graphics.blit(id, x, y, z, u, v, width, height, textureWidth, textureHeight);
        end(pose, graphics);
    }

    /** {@code blit(pose, x, y, u, v, width, height, textureWidth, textureHeight)}. */
    public static void blit(PoseStack pose, int x, int y, float u, float v, int width, int height,
            int textureWidth, int textureHeight) {
        blit(pose, x, y, width, height, u, v, width, height, textureWidth, textureHeight);
    }

    /** {@code blit(pose, x, y, width, height, u, v, uWidth, vHeight, textureWidth, textureHeight)}. */
    public static void blit(PoseStack pose, int x, int y, int width, int height, float u, float v, int uWidth, int vHeight,
            int textureWidth, int textureHeight) {
        ResourceLocation id = texture;
        if (id == null) return;
        GuiGraphics graphics = begin(pose);
        graphics.blit(id, x, y, width, height, u, v, uWidth, vHeight, textureWidth, textureHeight);
        end(pose, graphics);
    }

    /** {@code blit(pose, x, y, z, width, height, sprite)}. */
    public static void blit(PoseStack pose, int x, int y, int z, int width, int height, TextureAtlasSprite sprite) {
        GuiGraphics graphics = begin(pose);
        graphics.blit(x, y, z, width, height, sprite);
        end(pose, graphics);
    }

    /** The receiver of an instance call to the static sprite {@code blit} is dropped. */
    public static void blitSprite(Object receiver, PoseStack pose, int x, int y, int z, int width, int height,
            TextureAtlasSprite sprite) {
        blit(pose, x, y, z, width, height, sprite);
    }

    /** {@code fill(pose, minX, minY, maxX, maxY, color)}. */
    public static void fill(PoseStack pose, int minX, int minY, int maxX, int maxY, int color) {
        GuiGraphics graphics = begin(pose);
        graphics.fill(minX, minY, maxX, maxY, color);
        end(pose, graphics);
    }

    /** The instance {@code fillGradient(pose, minX, minY, maxX, maxY, from, to)} at the receiver's offset. */
    public static void fillGradient(Object receiver, PoseStack pose, int minX, int minY, int maxX, int maxY, int from, int to) {
        GuiGraphics graphics = begin(pose);
        graphics.fillGradient(minX, minY, maxX, maxY, getBlitOffset(receiver), from, to);
        end(pose, graphics);
    }

    /** The instance {@code hLine(pose, minX, maxX, y, color)}. */
    public static void hLine(Object receiver, PoseStack pose, int minX, int maxX, int y, int color) {
        GuiGraphics graphics = begin(pose);
        graphics.hLine(minX, maxX, y, color);
        end(pose, graphics);
    }

    /** The instance {@code vLine(pose, x, minY, maxY, color)}. */
    public static void vLine(Object receiver, PoseStack pose, int x, int minY, int maxY, int color) {
        GuiGraphics graphics = begin(pose);
        graphics.vLine(x, minY, maxY, color);
        end(pose, graphics);
    }

    /** {@code drawString(pose, font, text, x, y, color)}, which drew with a shadow. */
    public static void drawString(PoseStack pose, Font font, String text, int x, int y, int color) {
        drawText(font, pose, text, x, y, color, true);
    }

    /** {@code drawString(pose, font, text, x, y, color)} for a component. */
    public static void drawString(PoseStack pose, Font font, Component text, int x, int y, int color) {
        drawString(pose, font, text == null ? null : text.getVisualOrderText(), x, y, color);
    }

    /** {@code drawString(pose, font, text, x, y, color)} for an ordered sequence. */
    public static void drawString(PoseStack pose, Font font, FormattedCharSequence text, int x, int y, int color) {
        drawText(font, pose, text, x, y, color, true);
    }

    /** {@code drawCenteredString(pose, font, text, x, y, color)}. */
    public static void drawCenteredString(PoseStack pose, Font font, String text, int x, int y, int color) {
        GuiGraphics graphics = begin(pose);
        graphics.drawCenteredString(font, text, x, y, color);
        end(pose, graphics);
    }

    /** {@code drawCenteredString(pose, font, text, x, y, color)} for a component. */
    public static void drawCenteredString(PoseStack pose, Font font, Component text, int x, int y, int color) {
        GuiGraphics graphics = begin(pose);
        graphics.drawCenteredString(font, text, x, y, color);
        end(pose, graphics);
    }

    /** {@code drawCenteredString(pose, font, text, x, y, color)} for an ordered sequence. */
    public static void drawCenteredString(PoseStack pose, Font font, FormattedCharSequence text, int x, int y, int color) {
        GuiGraphics graphics = begin(pose);
        graphics.drawCenteredString(font, text, x, y, color);
        end(pose, graphics);
    }

    // ---- Font draws ------------------------------------------------------------------------

    /** {@code font.draw(pose, text, x, y, color)}: the text's end x. */
    public static int fontDraw(Font font, PoseStack pose, String text, float x, float y, int color) {
        return drawText(font, pose, text, x, y, color, false);
    }

    /** {@code font.drawShadow(pose, text, x, y, color)}. */
    public static int fontDrawShadow(Font font, PoseStack pose, String text, float x, float y, int color) {
        return drawText(font, pose, text, x, y, color, true);
    }

    /** {@code font.drawShadow(pose, text, x, y, color, bidirectional)}; the host lays text out the same either way. */
    public static int fontDrawShadow(Font font, PoseStack pose, String text, float x, float y, int color, boolean bidirectional) {
        return drawText(font, pose, text, x, y, color, true);
    }

    /** {@code font.draw(pose, text, x, y, color)} for a component. */
    public static int fontDraw(Font font, PoseStack pose, Component text, float x, float y, int color) {
        return drawText(font, pose, text == null ? null : text.getVisualOrderText(), x, y, color, false);
    }

    /** {@code font.drawShadow(pose, text, x, y, color)} for a component. */
    public static int fontDrawShadow(Font font, PoseStack pose, Component text, float x, float y, int color) {
        return drawText(font, pose, text == null ? null : text.getVisualOrderText(), x, y, color, true);
    }

    /** {@code font.draw(pose, text, x, y, color)} for an ordered sequence. */
    public static int fontDraw(Font font, PoseStack pose, FormattedCharSequence text, float x, float y, int color) {
        return drawText(font, pose, text, x, y, color, false);
    }

    /** {@code font.drawShadow(pose, text, x, y, color)} for an ordered sequence. */
    public static int fontDrawShadow(Font font, PoseStack pose, FormattedCharSequence text, float x, float y, int color) {
        return drawText(font, pose, text, x, y, color, true);
    }

    /** {@code font.drawWordWrap(pose, text, x, y, width, color)}. */
    public static void fontDrawWordWrap(Font font, PoseStack pose, FormattedText text, int x, int y, int width, int color) {
        GuiGraphics graphics = begin(pose);
        graphics.drawWordWrap(font, text, x, y, width, color);
        end(pose, graphics);
    }

    private static int drawText(Font font, PoseStack pose, String text, float x, float y, int color, boolean shadow) {
        if (text == null) return 0;
        GuiGraphics graphics = begin(pose);
        int left = (int) Math.floor(x);
        int top = (int) Math.floor(y);
        // The host draws text at whole positions; the fraction an old draw used is moved into the pose.
        boolean shifted = left != x || top != y;
        if (shifted) {
            graphics.pose().pushPose();
            graphics.pose().translate(x - left, y - top, 0.0F);
        }
        int end = graphics.drawString(font, text, left, top, color, shadow);
        if (shifted) graphics.pose().popPose();
        end(pose, graphics);
        return shifted ? end + Math.round(x - left) : end;
    }

    private static int drawText(Font font, PoseStack pose, FormattedCharSequence text, float x, float y, int color, boolean shadow) {
        if (text == null) return 0;
        GuiGraphics graphics = begin(pose);
        int left = (int) Math.floor(x);
        int top = (int) Math.floor(y);
        boolean shifted = left != x || top != y;
        if (shifted) {
            graphics.pose().pushPose();
            graphics.pose().translate(x - left, y - top, 0.0F);
        }
        int end = graphics.drawString(font, text, left, top, color, shadow);
        if (shifted) graphics.pose().popPose();
        end(pose, graphics);
        return shifted ? end + Math.round(x - left) : end;
    }

    // ---- screens and widgets ---------------------------------------------------------------

    /** {@code renderable.render(pose, x, y, delta)} on a screen or widget the old code held. */
    public static void render(Renderable renderable, PoseStack pose, int x, int y, float delta) {
        GuiGraphics graphics = begin(pose);
        renderable.render(graphics, x, y, delta);
        end(pose, graphics);
    }

    /** {@code component.renderImage(font, x, y, pose, itemRenderer, z)} on a tooltip component the old code held. */
    public static void renderImage(ClientTooltipComponent component, Font font, int x, int y, PoseStack pose, ItemRenderer itemRenderer,
            int z) {
        GuiGraphics graphics = begin(pose);
        component.renderImage(font, x, y, graphics);
        end(pose, graphics);
    }

    /** {@code recipeBook.renderGhostRecipe(pose, left, top, big, delta)}. */
    public static void renderGhostRecipe(RecipeBookComponent<?> book, PoseStack pose, int left, int top, boolean big, float delta) {
        GuiGraphics graphics = begin(pose);
        book.renderGhostRecipe(graphics, left, top, big, delta);
        end(pose, graphics);
    }

    /** {@code recipeBook.renderTooltip(pose, left, top, x, y)}. */
    public static void renderTooltip(RecipeBookComponent<?> book, PoseStack pose, int left, int top, int x, int y) {
        GuiGraphics graphics = begin(pose);
        book.renderTooltip(graphics, left, top, x, y);
        end(pose, graphics);
    }

    /** {@code screen.renderTooltip(pose, line, x, y)}. */
    public static void renderTooltip(Object screen, PoseStack pose, Component line, int x, int y) {
        GuiGraphics graphics = begin(pose);
        graphics.renderTooltip(Minecraft.getInstance().font, line, x, y);
        end(pose, graphics);
    }

    /** {@code screen.renderTooltip(pose, lines, x, y)} with ordered lines. */
    public static void renderTooltip(Object screen, PoseStack pose, List<? extends FormattedCharSequence> lines, int x, int y) {
        GuiGraphics graphics = begin(pose);
        graphics.renderTooltip(Minecraft.getInstance().font, lines, x, y);
        end(pose, graphics);
    }

    /** {@code screen.renderTooltip(pose, lines, image, x, y)}. */
    public static void renderTooltip(Object screen, PoseStack pose, List<Component> lines, Optional<TooltipComponent> image,
            int x, int y) {
        GuiGraphics graphics = begin(pose);
        graphics.renderTooltip(Minecraft.getInstance().font, lines, image, x, y);
        end(pose, graphics);
    }

    /** Forge's {@code screen.renderTooltip(pose, lines, image, x, y, font, stack)}. */
    public static void renderTooltip(Object screen, PoseStack pose, List<Component> lines, Optional<TooltipComponent> image,
            int x, int y, Font font, ItemStack stack) {
        // The host's own tooltip with a stack is a loader addition, so the plain one draws it.
        GuiGraphics graphics = begin(pose);
        graphics.renderTooltip(font == null ? Minecraft.getInstance().font : font, lines, image, x, y);
        end(pose, graphics);
    }

    /** {@code screen.renderTooltip(pose, stack, x, y)}. */
    public static void renderTooltip(Object screen, PoseStack pose, ItemStack stack, int x, int y) {
        GuiGraphics graphics = begin(pose);
        graphics.renderTooltip(Minecraft.getInstance().font, stack, x, y);
        end(pose, graphics);
    }

    /** {@code screen.renderComponentTooltip(pose, lines, x, y)}. */
    public static void renderComponentTooltip(Object screen, PoseStack pose, List<Component> lines, int x, int y) {
        GuiGraphics graphics = begin(pose);
        graphics.renderComponentTooltip(Minecraft.getInstance().font, lines, x, y);
        end(pose, graphics);
    }

    /** {@code screen.renderComponentHoverEffect(pose, style, x, y)}. */
    public static void renderComponentHoverEffect(Object screen, PoseStack pose, Style style, int x, int y) {
        GuiGraphics graphics = begin(pose);
        graphics.renderComponentHoverEffect(Minecraft.getInstance().font, style, x, y);
        end(pose, graphics);
    }

    // ---- item draws ------------------------------------------------------------------------

    /** {@code itemRenderer.renderGuiItem(stack, x, y)}: the item alone, as for a ghost slot. */
    public static void renderGuiItem(Object itemRenderer, ItemStack stack, int x, int y) {
        GuiGraphics graphics = beginItem();
        graphics.renderFakeItem(stack, x, y);
        endItem(graphics);
    }

    /** {@code itemRenderer.renderAndDecorateFakeItem(stack, x, y)}. */
    public static void renderAndDecorateFakeItem(Object itemRenderer, ItemStack stack, int x, int y) {
        renderGuiItem(itemRenderer, stack, x, y);
    }

    /** {@code itemRenderer.renderAndDecorateItem(stack, x, y)}, as the player holds it. */
    public static void renderAndDecorateItem(Object itemRenderer, ItemStack stack, int x, int y) {
        GuiGraphics graphics = beginItem();
        graphics.renderItem(stack, x, y);
        endItem(graphics);
    }

    /** {@code itemRenderer.renderAndDecorateItem(stack, x, y, seed)}. */
    public static void renderAndDecorateItem(Object itemRenderer, ItemStack stack, int x, int y, int seed) {
        GuiGraphics graphics = beginItem();
        graphics.renderItem(stack, x, y, seed);
        endItem(graphics);
    }

    /** {@code itemRenderer.renderAndDecorateItem(stack, x, y, seed, depth)}. */
    public static void renderAndDecorateItem(Object itemRenderer, ItemStack stack, int x, int y, int seed, int depth) {
        GuiGraphics graphics = beginItem();
        graphics.renderItem(stack, x, y, seed, depth);
        endItem(graphics);
    }

    /** {@code itemRenderer.renderAndDecorateItem(entity, stack, x, y, seed)}. */
    public static void renderAndDecorateItem(Object itemRenderer, LivingEntity entity, ItemStack stack, int x, int y, int seed) {
        GuiGraphics graphics = beginItem();
        graphics.renderItem(entity, stack, x, y, seed);
        endItem(graphics);
    }

    /** The 1.16 {@code itemRenderer.renderAndDecorateItem(entity, stack, x, y)}. */
    public static void renderAndDecorateItem(Object itemRenderer, LivingEntity entity, ItemStack stack, int x, int y) {
        renderAndDecorateItem(itemRenderer, entity, stack, x, y, 0);
    }

    /** {@code itemRenderer.renderGuiItemDecorations(font, stack, x, y)}: the count and durability bar. */
    public static void renderGuiItemDecorations(Object itemRenderer, Font font, ItemStack stack, int x, int y) {
        GuiGraphics graphics = beginItem();
        graphics.renderItemDecorations(font, stack, x, y);
        endItem(graphics);
    }

    /** {@code itemRenderer.renderGuiItemDecorations(font, stack, x, y, text)}. */
    public static void renderGuiItemDecorations(Object itemRenderer, Font font, ItemStack stack, int x, int y, String text) {
        GuiGraphics graphics = beginItem();
        graphics.renderItemDecorations(font, stack, x, y, text);
        endItem(graphics);
    }

    // The old item draws placed items by the model view stack alone, not by the screen's pose stack.
    private static GuiGraphics beginItem() {
        GuiGraphics graphics = fresh();
        float offset = itemBlitOffset;
        if (offset != 0.0F) graphics.pose().translate(0.0F, 0.0F, offset);
        return graphics;
    }

    private static void endItem(GuiGraphics graphics) {
        graphics.flush();
    }
}
