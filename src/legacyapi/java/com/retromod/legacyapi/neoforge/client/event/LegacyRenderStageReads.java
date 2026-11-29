/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.client.event;

import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/** The level stage event's float partial tick, which NeoForge 1.21 replaced with the frame's delta tracker. */
public final class LegacyRenderStageReads {

    private LegacyRenderStageReads() {}

    /** {@code event.getPartialTick()} as Forge 1.20.1 handed it out: the frame's partial tick. */
    public static float partialTick(RenderLevelStageEvent event) {
        return event.getPartialTick().getGameTimeDeltaPartialTick(false);
    }
}
