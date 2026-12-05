/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client;

import com.mojang.blaze3d.platform.Lighting;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.world.entity.player.PlayerModelType;
import org.joml.Vector3f;

/** Single client members later versions removed, each answered through what replaced it. */
public final class LegacyClientLinkGaps {

    private LegacyClientLinkGaps() {}

    /** {@code player.getModelName()}: "slim" for the slim arm model and "default" for the wide one, as before 1.20.2. */
    public static String getModelName(AbstractClientPlayer player) {
        return player.getSkin().model() == PlayerModelType.SLIM ? "slim" : "default";
    }

    /** {@code graphics.renderComponentHoverEffect(font, style, x, y)}: the tooltip of the style's text or item hover, for this frame. */
    public static void extractComponentHoverEffect(GuiGraphicsExtractor graphics, Font font, Style style, int x, int y) {
        if (style == null) return;
        HoverEvent hover = style.getHoverEvent();
        // Text wraps at half the screen, but never narrower than 200, as the old effect wrapped it.
        if (hover instanceof HoverEvent.ShowText text) {
            graphics.setTooltipForNextFrame(font.split(text.value(), Math.max(graphics.guiWidth() / 2, 200)), x, y);
        } else if (hover instanceof HoverEvent.ShowItem item) {
            graphics.setTooltipForNextFrame(font, item.item().create(), x, y);
        }
    }

    /** {@code camera.getPartialTickTime()}: 26.1 asks for the frame's delta tracker, which the client holds. */
    public static float getPartialTickTime(Camera camera) {
        return camera.getCameraEntityPartialTicks(Minecraft.getInstance().getDeltaTracker());
    }

    /** {@code RenderSystem.setupGui3DDiffuseLighting(light0, light1)}: the game's own lighting for 3D items in a screen. */
    public static void setupGui3DDiffuseLighting(Vector3f light0, Vector3f light1) {
        Minecraft.getInstance().gameRenderer.lighting().setupFor(Lighting.Entry.ITEMS_3D);
    }
}
