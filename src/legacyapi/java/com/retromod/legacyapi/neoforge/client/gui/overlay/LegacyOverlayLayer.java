/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.client.gui.overlay;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.client.gui.GuiLayer;

/** One old overlay as a NeoForge GUI layer, in the layer shape of NeoForge 26.1 to 26.3 and of 26.4. */
final class LegacyOverlayLayer implements GuiLayer {

    private final Identifier id;
    private final IGuiOverlay overlay;

    LegacyOverlayLayer(Identifier id, IGuiOverlay overlay) {
        this.id = id;
        this.overlay = overlay;
    }

    @Override
    public void render(GuiGraphicsExtractor graphics, DeltaTracker delta) {
        LegacyGuiLayers.draw(id, overlay, graphics, delta);
    }

    /** NeoForge 26.4's layer shape, which dropped the delta tracker; the game still keeps one. */
    public void render(GuiGraphicsExtractor graphics) {
        render(graphics, Minecraft.getInstance().getDeltaTracker());
    }
}
