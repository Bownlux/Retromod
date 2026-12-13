/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.gui.components;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ScaledWidgetSprites;
import net.minecraft.client.gui.components.SpriteIconButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.WidgetSprites;
import net.minecraft.network.chat.Component;

/** 26.3's {@code SpriteIconButton.CenteredIcon} on 26.4, which draws an icon-only sprite button centered itself. */
public class LegacyCenteredIconButton extends SpriteIconButton {

    /** 26.3's constructor; 26.4 has no sprite offset, so the icon sits in the middle of the button. */
    protected LegacyCenteredIconButton(int width, int height, Component message, int spriteWidth, int spriteHeight,
            int spriteOffsetX, int spriteOffsetY, WidgetSprites sprite, Button.OnPress onPress, Component tooltip,
            Button.CreateNarration narration, boolean switchToLoadingAfterPress) {
        super(0, 0, width, height, message, new ScaledWidgetSprites(sprite, spriteWidth, spriteHeight),
                SpriteIconButton.DisplayState.ICON_ONLY, onPress, tooltip == null ? null : Tooltip.create(tooltip), narration,
                switchToLoadingAfterPress);
    }

    /** 26.3's draw, which an old subclass calls as super; 26.4 reads the mouse and tick from the extractor. */
    public void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractContents(graphics);
    }
}
