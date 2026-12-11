/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.client.gui;

import java.util.function.BiConsumer;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.neoforged.neoforge.client.gui.GuiLayer;

/** A 26.3 HUD layer lambda, drawn by NeoForge 26.4 with the frame's timing read from the game. */
final class LegacyTrackedGuiLayer implements GuiLayer {

    private final BiConsumer<GuiGraphicsExtractor, DeltaTracker> layer;

    LegacyTrackedGuiLayer(BiConsumer<GuiGraphicsExtractor, DeltaTracker> layer) {
        this.layer = layer;
    }

    @Override
    public void render(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        layer.accept(graphics, deltaTracker);
    }

    @Override
    public void render(GuiGraphicsExtractor graphics) {
        layer.accept(graphics, LegacyTrackedLayers.deltaTracker());
    }
}
