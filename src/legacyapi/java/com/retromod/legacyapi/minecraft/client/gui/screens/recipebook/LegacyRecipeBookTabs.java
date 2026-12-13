/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.gui.screens.recipebook;

import com.retromod.shim.common.embedded.LegacyLog;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import net.minecraft.client.gui.components.WidgetSprites;
import net.minecraft.client.gui.screens.recipebook.RecipeBookComponent;
import net.minecraft.resources.Identifier;

/** 26.3's {@code RecipeBookComponent.tabButtons} on 26.4, whose category tabs are the buttons of a tab bar. */
public final class LegacyRecipeBookTabs {

    private static volatile Field tabBar;

    private LegacyRecipeBookTabs() {}

    /** The book's tab buttons, which a mod reads for their positions; empty before the book first lays out. */
    public static List<?> tabButtons(RecipeBookComponent<?> component) {
        try {
            Object bar = bar().get(component);
            if (bar == null) return List.of();
            // The bar's children are exactly its tab buttons.
            Method children = bar.getClass().getMethod("children");
            return (List<?>) children.invoke(bar);
        } catch (ReflectiveOperationException | RuntimeException unreachable) {
            LegacyLog.warnOnce("recipe book tabs", "Retromod could not reach the recipe book's tabs, so an old mod "
                    + "sees none: " + unreachable);
            return List.of();
        }
    }

    /** 26.3's {@code RecipeBookTabButton.SPRITES}: 26.4 keeps the same two sprites for the book's tabs. */
    public static WidgetSprites tabSprites() {
        return new WidgetSprites(Identifier.withDefaultNamespace("recipe_book/tab"),
                Identifier.withDefaultNamespace("recipe_book/tab_selected"));
    }

    // The tab bar is private, and the mod reads the old field from its own classes.
    private static Field bar() throws NoSuchFieldException {
        Field field = tabBar;
        if (field == null) {
            field = RecipeBookComponent.class.getDeclaredField("tabBar");
            field.setAccessible(true);
            tabBar = field;
        }
        return field;
    }
}
