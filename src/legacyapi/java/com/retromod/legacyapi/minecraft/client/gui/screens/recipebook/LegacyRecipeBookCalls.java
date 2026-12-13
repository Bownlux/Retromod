/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.gui.screens.recipebook;

import com.retromod.legacyapi.minecraft.client.gui.screens.inventory.LegacyContainerSlots;
import com.retromod.shim.common.embedded.LegacyLog;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.inventory.SlotWidget;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.recipebook.RecipeBookComponent;
import net.minecraft.client.gui.screens.recipebook.RecipeBookPage;
import net.minecraft.client.gui.screens.recipebook.RecipeCollection;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.crafting.display.RecipeDisplayId;

/** 26.3's recipe book calls on 26.4, whose book is a widget that clicks slot widgets and keeps the last recipe itself. */
public final class LegacyRecipeBookCalls {

    // 26.3's book took 177 pixels beside a screen at least 200 pixels wider than its container.
    private static final int BOOK_SHIFT = 177;
    private static final int BOOK_WIDTH = 200;
    private static final Map<String, Field> FIELDS = new ConcurrentHashMap<>();

    private LegacyRecipeBookCalls() {}

    /** {@code book.slotClicked(slot)}: clears a ghost recipe when its crafting slot is clicked, through the slot's widget. */
    public static void slotClicked(RecipeBookComponent<?> book, Slot slot) {
        SlotWidget widget = null;
        if (Minecraft.getInstance().gui.screen() instanceof AbstractContainerScreen<?> screen) {
            widget = LegacyContainerSlots.widgetFor(screen, slot);
        }
        // With no widget, 26.4 has nothing to clear, as 26.3 had nothing for a click outside every slot.
        if (widget != null) book.slotClicked(widget);
    }

    /** {@code book.updateScreenPosition(width, imageWidth)}: the container's left edge beside an open, fitting book. */
    public static int updateScreenPosition(RecipeBookComponent<?> book, int width, int imageWidth) {
        if (book.isActive() && !book.isWidthTooNarrow()) return BOOK_SHIFT + (width - imageWidth - BOOK_WIDTH) / 2;
        return (width - imageWidth) / 2;
    }

    /** {@code page.getLastClickedRecipe()}: the recipe last chosen in the page's book. */
    public static RecipeDisplayId getLastClickedRecipe(RecipeBookPage page) {
        return (RecipeDisplayId) bookField(page, "lastRecipe");
    }

    /** {@code page.getLastClickedRecipeCollection()}: the collection that recipe was chosen from. */
    public static RecipeCollection getLastClickedRecipeCollection(RecipeBookPage page) {
        return (RecipeCollection) bookField(page, "lastRecipeCollection");
    }

    // The page and the book keep both privately; 26.4 records the choice on the book rather than the page.
    private static Object bookField(RecipeBookPage page, String name) {
        Object book = read(RecipeBookPage.class, "parent", page);
        return book == null ? null : read(RecipeBookComponent.class, name, book);
    }

    private static Object read(Class<?> owner, String name, Object target) {
        Field field = FIELDS.computeIfAbsent(owner.getName() + '.' + name, key -> {
            try {
                Field found = owner.getDeclaredField(name);
                found.setAccessible(true);
                return found;
            } catch (ReflectiveOperationException | RuntimeException missing) {
                LegacyLog.warnOnce("recipe book " + name, "This Minecraft version has no recipe book field " + name
                        + ", so an old mod sees no last clicked recipe.");
                return null;
            }
        });
        try {
            return field == null ? null : field.get(target);
        } catch (IllegalAccessException unreachable) {
            return null;
        }
    }
}
