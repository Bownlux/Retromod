/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.gui.screens.inventory;

import net.minecraft.client.gui.components.inventory.SlotWidget;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;

import java.lang.reflect.Method;

/** 26.3's {@code AbstractContainerScreen.hoveredSlot} on 26.4, which keeps the hovered slot's widget instead. */
public final class LegacyHoveredSlot {

    private static volatile Method getter;

    private LegacyHoveredSlot() {}

    public static Slot hoveredSlot(AbstractContainerScreen<?> screen) {
        SlotWidget widget = hoveredWidget(screen);
        return widget == null ? null : widget.slot();
    }

    // getHoveredSlot is protected, and a mod reads the field from any class that holds the screen.
    private static SlotWidget hoveredWidget(AbstractContainerScreen<?> screen) {
        try {
            Method method = getter;
            if (method == null) {
                method = AbstractContainerScreen.class.getDeclaredMethod("getHoveredSlot");
                method.setAccessible(true);
                getter = method;
            }
            return (SlotWidget) method.invoke(screen);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Retromod could not read the hovered slot of " + screen.getClass().getName(), e);
        }
    }
}
