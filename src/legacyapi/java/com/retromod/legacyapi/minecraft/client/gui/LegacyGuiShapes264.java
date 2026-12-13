/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.gui;

import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSelectionList;
import net.minecraft.client.gui.components.SpriteIconButton;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.progress.ChunkLoadStatusView;

/** Public 26.3 GUI calls whose 26.4 member took another argument or went away. */
public final class LegacyGuiShapes264 {

    private LegacyGuiShapes264() {}

    /** {@code LevelLoadingScreen.extractChunksForRendering(...)}: 26.4 asks one more flag, which its own screen passes as false. */
    public static void extractChunksForRendering(GuiGraphicsExtractor graphics, int x, int y, int size, int spacing,
            ChunkLoadStatusView view) {
        LevelLoadingScreen.extractChunksForRendering(graphics, x, y, size, spacing, view, false);
    }

    /** {@code builder.spriteOffset(x, y)}: 26.4 centers the icon and has no offset, so the builder is returned unchanged. */
    public static SpriteIconButton.Builder<?> spriteOffset(SpriteIconButton.Builder<?> builder, int x, int y) {
        return builder;
    }

    /** {@code list.narrateListElementPosition(output, entry)}: narrates "position of count", as 26.3 did for a list of two or more. */
    public static void narrateListElementPosition(AbstractSelectionList<?> list, NarrationElementOutput output, Object entry) {
        List<?> children = list.children();
        if (children.size() <= 1) return;
        int index = children.indexOf(entry);
        if (index == -1) return;
        output.add(NarratedElementType.POSITION, Component.translatable("narrator.position.list", index + 1, children.size()));
    }
}
