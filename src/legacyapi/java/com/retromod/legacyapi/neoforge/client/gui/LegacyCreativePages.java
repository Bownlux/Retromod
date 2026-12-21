/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.client.gui;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.item.CreativeModeTab;

/** NeoForge 26.3's creative screen page calls, answered from the page manager NeoForge 26.4 gives the screen. */
public final class LegacyCreativePages {

    private static final String MANAGER = "net.neoforged.neoforge.client.gui.CreativeModeTabPageManager";

    private LegacyCreativePages() {}

    /** The screen's pages, one per tab list of its page manager; empty before the screen has one. */
    public static List<LegacyCreativeTabsScreenPage> pages(Object screen) {
        List<LegacyCreativeTabsScreenPage> pages = new ArrayList<>();
        for (List<CreativeModeTab> tabs : managerPages(manager(screen))) pages.add(new LegacyCreativeTabsScreenPage(tabs));
        return pages;
    }

    /** The page the screen shows. */
    public static LegacyCreativeTabsScreenPage getCurrentPage(Object screen) {
        Object manager = manager(screen);
        if (manager == null) return null;
        List<List<CreativeModeTab>> pages = managerPages(manager);
        int current = (Integer) read(manager, "currentPageIdx");
        return current >= 0 && current < pages.size() ? new LegacyCreativeTabsScreenPage(pages.get(current)) : null;
    }

    /** Shows {@code page}, as the screen's own page buttons do; a page the screen does not have changes nothing. */
    public static void setCurrentPage(Object screen, LegacyCreativeTabsScreenPage page) {
        Object manager = manager(screen);
        int index = page == null ? -1 : managerPages(manager).indexOf(page.pageTabs());
        if (index < 0) return;
        try {
            Method setPage = manager.getClass().getDeclaredMethod("setPage", int.class, boolean.class);
            setPage.setAccessible(true);
            setPage.invoke(manager, index, true);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            throw new IllegalStateException("Retromod could not turn NeoForge's creative tab page: " + failure, failure);
        }
    }

    // The screen holds its page manager in a field NeoForge added; it is found by its type.
    private static Object manager(Object screen) {
        for (Class<?> type = screen.getClass(); type != null; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (!field.getType().getName().equals(MANAGER)) continue;
                try {
                    field.setAccessible(true);
                    return field.get(screen);
                } catch (ReflectiveOperationException | RuntimeException failure) {
                    throw new IllegalStateException("Retromod could not read the creative screen's pages: " + failure, failure);
                }
            }
        }
        throw new IllegalStateException("This creative screen has no NeoForge page manager for Retromod to read.");
    }

    @SuppressWarnings("unchecked")
    private static List<List<CreativeModeTab>> managerPages(Object manager) {
        Object pages = manager == null ? null : read(manager, "pages");
        return pages instanceof List<?> list ? (List<List<CreativeModeTab>>) list : List.of();
    }

    private static Object read(Object owner, String name) {
        try {
            Field field = owner.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(owner);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            throw new IllegalStateException("Retromod could not read " + name + " of NeoForge's page manager: " + failure, failure);
        }
    }
}
