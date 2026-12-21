/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer;

import net.minecraft.client.gui.components.debug.DebugFact;
import net.minecraft.client.renderer.extract.LevelExtractor;

/** 26.3's one-line section statistics on 26.4, which reports them as labeled facts for its debug screen. */
public final class LegacyLevelStatistics {

    private LegacyLevelStatistics() {}

    /** {@code extractor.sectionStatistics()}: each of 26.4's facts as {@code label: value}, joined into one line. */
    public static String sectionStatistics(LevelExtractor extractor) {
        StringBuilder line = new StringBuilder();
        extractor.sectionStatistics((label, fill) -> {
            DebugFact fact = new DebugFact();
            fill.accept(fact);
            if (!line.isEmpty()) line.append(", ");
            line.append(label).append(": ").append(fact.result().getString());
        });
        return line.toString();
    }
}
