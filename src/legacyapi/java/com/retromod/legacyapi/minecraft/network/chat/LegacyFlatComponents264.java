/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.network.chat;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;

/** 26.3's {@code Component.toFlatList}, which 26.4 removed: one plain component per styled run of text; it links only on 26.4 and newer. */
public final class LegacyFlatComponents264 {

    private LegacyFlatComponents264() {}

    public static List<Component> toFlatList(Component component) {
        return toFlatList(component, Style.EMPTY);
    }

    /** Each non-empty run of text with the style it ends up with, starting from {@code style}. */
    public static List<Component> toFlatList(Component component, Style style) {
        List<Component> runs = new ArrayList<>();
        component.visitUnbounded((runStyle, text) -> {
            if (!text.isEmpty()) runs.add(Component.literal(text).withStyle(runStyle));
            return Optional.empty();
        }, style);
        return runs;
    }
}
