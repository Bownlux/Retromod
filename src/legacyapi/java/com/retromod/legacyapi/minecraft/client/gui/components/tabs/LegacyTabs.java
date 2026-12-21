/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.gui.components.tabs;

import net.minecraft.client.gui.components.tabs.GridLayoutTab;
import net.minecraft.client.gui.components.tabs.MenuTabBar;
import net.minecraft.client.gui.components.tabs.Tab;
import net.minecraft.network.chat.Component;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/** 26.3's tab titles on 26.4, where the tab bar names each tab and a tab no longer knows its own title. */
public final class LegacyTabs {

    // The title an old tab passed to super(title), held until its constructor returns.
    private static final ThreadLocal<Component> PENDING = new ThreadLocal<>();
    private static final Map<Tab, Component> TITLES = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Class<?>, Optional<Method>> OWN_GETTERS = new ConcurrentHashMap<>();

    private LegacyTabs() {}

    /** Called where an old tab's constructor called {@code super(title)}, just before the host's {@code super()}. */
    public static void stashTitle(Component title) {
        PENDING.set(title);
    }

    /** Called right after that {@code super()} returns, with the new tab. */
    public static void claimTitle(Tab tab) {
        Component title = PENDING.get();
        PENDING.remove();
        if (title != null) TITLES.put(tab, title);
    }

    /** {@code new GridLayoutTab(title)}: 26.4's untitled tab, with the title kept for the tab bar to read. */
    public static GridLayoutTab gridTab(Component title) {
        GridLayoutTab tab = new GridLayoutTab();
        if (title != null) TITLES.put(tab, title);
        return tab;
    }

    /** The title an old tab was built with; the {@code getTabTitle()} Retromod adds to the tab returns it. */
    public static Component claimedTitle(Tab tab) {
        Component title = TITLES.get(tab);
        return title != null ? title : Component.empty();
    }

    /** 26.3's {@code tab.getTabTitle()}: the tab's own getter, which may compute it, else the title it was built with. */
    public static Component title(Tab tab) {
        Method own = OWN_GETTERS.computeIfAbsent(tab.getClass(), LegacyTabs::ownGetter).orElse(null);
        if (own == null) return claimedTitle(tab);
        try {
            return (Component) own.invoke(tab);
        } catch (IllegalAccessException e) {
            // A getter that stayed out of reach still leaves the title the tab was built with.
            return claimedTitle(tab);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Retromod could not read the title of tab " + tab.getClass().getName(), e);
        }
    }

    public static MenuTabBar.Builder addTab(MenuTabBar.Builder builder, Tab tab) {
        return builder.addTab(title(tab), tab);
    }

    public static MenuTabBar.Builder addTabs(MenuTabBar.Builder builder, Tab... tabs) {
        for (Tab tab : tabs) builder.addTab(title(tab), tab);
        return builder;
    }

    // Old tabs declare it: those that implement Tab kept the one the old interface asked for, and Retromod adds one to
    // those that extend GridLayoutTab.
    private static Optional<Method> ownGetter(Class<?> type) {
        try {
            Method getter = type.getMethod("getTabTitle");
            // Tab classes are usually private, package-private or anonymous, so their public getter needs opening.
            getter.trySetAccessible();
            return Optional.of(getter);
        } catch (NoSuchMethodException e) {
            return Optional.empty();
        }
    }
}
