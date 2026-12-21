/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.client.gui;

import java.util.function.BiConsumer;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.gui.GuiLayer;

/** NeoForge 26.3's HUD layer and item overlay calls, which 26.4 makes without the frame's delta tracker. */
public final class LegacyTrackedLayers {

    private LegacyTrackedLayers() {}

    /** The frame's timing, which 26.4 no longer hands these calls. */
    public static DeltaTracker deltaTracker() {
        return Minecraft.getInstance().getDeltaTracker();
    }

    /** A 26.3 HUD layer lambda, built as a two-argument consumer, as a 26.4 layer. */
    public static GuiLayer layer(BiConsumer<GuiGraphicsExtractor, DeltaTracker> layer) {
        return new LegacyTrackedGuiLayer(layer);
    }

    /** {@code layer.render(graphics, deltaTracker)}: 26.4's layer reads the timing itself. */
    public static void render(GuiLayer layer, GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        layer.render(graphics);
    }

    /** {@code extensions.renderFirstPersonOverlay(stack, slot, player, graphics, deltaTracker)}. */
    public static void renderFirstPersonOverlay(IClientItemExtensions extensions, ItemStack stack, EquipmentSlot slot, Player player,
            GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        extensions.renderFirstPersonOverlay(stack, slot, player, graphics);
    }
}
