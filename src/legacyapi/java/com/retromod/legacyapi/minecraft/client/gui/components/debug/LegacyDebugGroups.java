/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.gui.components.debug;

import java.util.Collection;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.gui.components.debug.DebugGroup;
import net.minecraft.client.gui.components.debug.DebugGroups;
import net.minecraft.client.gui.components.debug.DebugScreenDisplayer;
import net.minecraft.resources.Identifier;

/** 26.3's debug screen lines and groups named by id, on 26.4, where every line goes to a group object. */
public final class LegacyDebugGroups {

    // One group per old id, so the screen sees the same group every frame and keeps its place.
    private static final Map<Identifier, DebugGroup> GROUPS = new ConcurrentHashMap<>();

    private LegacyDebugGroups() {}

    /** {@code displayer.addToGroup(id, lines)}. */
    public static void addToGroup(DebugScreenDisplayer displayer, Identifier id, Collection<String> lines) {
        displayer.addToGroup(group(id), lines);
    }

    /** {@code displayer.addToGroup(id, line)}. */
    public static void addToGroup(DebugScreenDisplayer displayer, Identifier id, String line) {
        displayer.addToGroup(group(id), line);
    }

    /** {@code displayer.addLine(line)}: 26.4 moved its own plain lines to the titleless misc group, where this one goes too. */
    public static void addLine(DebugScreenDisplayer displayer, String line) {
        displayer.addToGroup(DebugGroups.MISC, line);
    }

    // 26.3 drew an id's lines together without a title, as a titleless group does.
    private static DebugGroup group(Identifier id) {
        return GROUPS.computeIfAbsent(id, ignored -> DebugGroup.Builder.titleless().build());
    }
}
