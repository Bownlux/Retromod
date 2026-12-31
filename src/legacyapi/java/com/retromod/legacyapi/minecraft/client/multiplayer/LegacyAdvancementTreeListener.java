/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.multiplayer;

import net.minecraft.advancements.AdvancementNode;
import net.minecraft.advancements.AdvancementProgress;

/** The per-node advancement callbacks 26.1 sent a client listener, which an old listener still declares. */
public interface LegacyAdvancementTreeListener {

    void onAddAdvancementRoot(AdvancementNode root);

    void onRemoveAdvancementRoot(AdvancementNode root);

    void onAddAdvancementTask(AdvancementNode task);

    void onRemoveAdvancementTask(AdvancementNode task);

    void onUpdateAdvancementProgress(AdvancementNode node, AdvancementProgress progress);
}
