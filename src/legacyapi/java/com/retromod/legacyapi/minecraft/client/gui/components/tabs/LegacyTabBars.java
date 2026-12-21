/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.gui.components.tabs;

import java.lang.reflect.Constructor;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.components.TabButton;
import net.minecraft.client.gui.components.tabs.MenuTabBar;
import net.minecraft.client.gui.components.tabs.Tab;
import net.minecraft.client.gui.components.tabs.TabManager;
import net.minecraft.client.gui.components.tabs.TabNavigationBar;
import net.minecraft.network.chat.Component;

/** 26.3's tab bar constructor on 26.4, which takes tab groups by alignment and a name instead of button and tab lists. */
public final class LegacyTabBars {

    private LegacyTabBars() {}

    /** {@code new MenuTabBar(x, y, width, height, manager, buttons, tabs)}: 26.4's bar with the old lists as one group. */
    public static MenuTabBar menuTabBar(int x, int y, int width, int height, TabManager manager, List<?> buttons, List<?> tabs) {
        return new MenuTabBar(x, y, width, height, manager, groups(buttons, tabs), Component.empty());
    }

    /** The old button and tab lists as 26.4's tab groups. */
    public static Map<TabNavigationBar.Align, TabNavigationBar.TabGroup> groups(List<?> buttons, List<?> tabs) {
        Map<TabNavigationBar.Align, TabNavigationBar.TabGroup> groups = new EnumMap<>(TabNavigationBar.Align.class);
        TabNavigationBar.TabGroup group = newGroup();
        int count = Math.min(buttons.size(), tabs.size());
        // 26.4's builder puts a tab given no place at the start of the bar, so the old tabs go there in their old order.
        for (int i = 0; i < count; i++) group.add((TabButton) buttons.get(i), (Tab) tabs.get(i));
        groups.put(TabNavigationBar.Align.LEFT_OR_TOP, group);
        return groups;
    }

    // A group's constructor is protected in a final class, so only its own package can call it directly.
    private static TabNavigationBar.TabGroup newGroup() {
        try {
            Constructor<TabNavigationBar.TabGroup> constructor = TabNavigationBar.TabGroup.class.getDeclaredConstructor();
            constructor.setAccessible(true);
            return constructor.newInstance();
        } catch (ReflectiveOperationException | RuntimeException closed) {
            throw new IllegalStateException("Retromod could not build a tab group for an old tab bar", closed);
        }
    }
}
