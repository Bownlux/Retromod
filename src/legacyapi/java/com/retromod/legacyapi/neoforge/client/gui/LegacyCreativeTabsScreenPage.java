/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.client.gui;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.minecraft.world.item.CreativeModeTab;
import net.neoforged.neoforge.common.CreativeModeTabRegistry;

/** NeoForge 26.3's page of creative tabs, which 26.4 replaced with a page manager holding plain tab lists. */
public final class LegacyCreativeTabsScreenPage {

    // A page shows two rows of five tabs, as the creative screen lays them out.
    private static final int TABS_PER_ROW = 5;

    private final List<CreativeModeTab> tabs;

    public LegacyCreativeTabsScreenPage(List<CreativeModeTab> tabs) {
        this.tabs = tabs;
    }

    /** The tabs the screen shows with this page: the page's own, then the ones every page shows, such as search. */
    public List<CreativeModeTab> getVisibleTabs() {
        List<CreativeModeTab> visible = new ArrayList<>();
        addShown(visible, tabs);
        addShown(visible, CreativeModeTabRegistry.getDefaultTabs());
        return Collections.unmodifiableList(visible);
    }

    /** The page's own tabs, as the page manager holds them. */
    public List<CreativeModeTab> pageTabs() {
        // Public, not package-private: a mod may borrow this class from a library and the pages class from itself.
        return tabs;
    }

    /** Whether the tab sits in the top row. */
    public boolean isTop(CreativeModeTab tab) {
        int index = tabs.indexOf(tab);
        // A tab outside the page, such as search, sits where its own row says, as 26.4's page manager places it.
        return index >= 0 ? index < TABS_PER_ROW : tab.row() == CreativeModeTab.Row.TOP;
    }

    /** The tab's column in its row. */
    public int getColumn(CreativeModeTab tab) {
        int index = tabs.indexOf(tab);
        return index >= 0 ? index % TABS_PER_ROW : tab.column();
    }

    /** The tab the page opens on: its first. */
    public CreativeModeTab getDefaultTab() {
        return tabs.isEmpty() ? null : tabs.get(0);
    }

    // NeoForge 26.3 and 26.4 both leave out a tab that hides itself, such as operator blocks for a player who is not one.
    private static void addShown(List<CreativeModeTab> visible, List<CreativeModeTab> candidates) {
        for (CreativeModeTab tab : candidates) {
            if (tab.shouldDisplay()) visible.add(tab);
        }
    }

    // Two views of the same page of the manager compare equal, so a list of pages finds the current one.
    @Override
    public boolean equals(Object other) {
        return other instanceof LegacyCreativeTabsScreenPage page && page.tabs.equals(tabs);
    }

    @Override
    public int hashCode() {
        return tabs.hashCode();
    }
}
