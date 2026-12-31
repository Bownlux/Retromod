/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.gui.components.tabs;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.components.TabButton;
import net.minecraft.client.gui.components.tabs.MenuTabBar;
import net.minecraft.client.gui.components.tabs.Tab;
import net.minecraft.client.gui.components.tabs.TabManager;
import net.minecraft.client.gui.components.tabs.TabNavigationBar;
import net.minecraft.client.gui.layouts.FrameLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.network.chat.Component;

/** 26.1's and 26.3's tab bars on 26.4: their constructors, and the row and width a 26.1 accessor of the bar reads. */
public final class LegacyTabBars {

    // 26.1's bar was always this high, and its menu tab bar is 26.4's bar of that shape.
    private static final int OLD_HEIGHT = 24;
    // The protected frame 26.4's bar keeps its rows in, read reflectively from outside its package.
    private static volatile Field frameField;

    private LegacyTabBars() {}

    /** The arguments of 26.4's menu tab bar constructor that a subclass of 26.1's bar gave; the rest are 26.1's fixed shape. */
    public record OldBar(int width, TabManager manager, Map<TabNavigationBar.Align, TabNavigationBar.TabGroup> groups) {}

    /** {@code new TabNavigationBar(width, manager, tabs)}, 26.1's full-width bar: 26.4's menu tab bar with the same tabs. */
    public static TabNavigationBar oldBar(int width, TabManager manager, Iterable<?> tabs) {
        MenuTabBar.Builder builder = MenuTabBar.builder(manager, width);
        for (Object tab : tabs) builder.addTab(LegacyTabs.title((Tab) tab), (Tab) tab);
        return builder.build();
    }

    /** {@code super(width, manager, tabs)} in a subclass of 26.1's bar, as what 26.4's menu tab bar constructor takes. */
    public static OldBar oldBarArguments(int width, TabManager manager, Iterable<?> tabs) {
        Map<TabNavigationBar.Align, TabNavigationBar.TabGroup> groups = new EnumMap<>(TabNavigationBar.Align.class);
        // Each tab gets the menu button 26.4's builder makes, titled as 26.1 titled it, at the start of the bar.
        for (Object each : tabs) {
            Tab tab = (Tab) each;
            TabNavigationBar.TabGroup group = groups.computeIfAbsent(TabNavigationBar.Align.LEFT_OR_TOP, align -> newGroup());
            group.add(new MenuTabBar.MenuTabButton(manager, tab, 0, OLD_HEIGHT, LegacyTabs.title(tab)), tab);
        }
        return new OldBar(width, manager, groups);
    }

    /** {@code bar.layout} as 26.1 typed it: the row of the bar's first group, which holds every tab of a bar built the 26.1 way. */
    public static LinearLayout rowLayout(TabNavigationBar bar) {
        LinearLayout[] row = new LinearLayout[1];
        // 26.4's constructor adds one row per group to the frame, in the order of the groups, the start of the bar first.
        frame(bar).visitChildren(child -> {
            if (row[0] == null && child instanceof LinearLayout linear) row[0] = linear;
        });
        return row[0];
    }

    /** {@code bar.width}: 26.4's bar is a widget and keeps its width there. */
    public static int width(TabNavigationBar bar) {
        return bar.getWidth();
    }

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

    private static FrameLayout frame(TabNavigationBar bar) {
        try {
            Field field = frameField;
            if (field == null) {
                field = TabNavigationBar.class.getDeclaredField("layout");
                field.setAccessible(true);
                frameField = field;
            }
            return (FrameLayout) field.get(bar);
        } catch (ReflectiveOperationException | RuntimeException closed) {
            throw new IllegalStateException("Retromod could not read the row of tabs of an old tab bar", closed);
        }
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
