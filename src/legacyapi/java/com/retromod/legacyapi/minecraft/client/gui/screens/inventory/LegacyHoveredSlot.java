/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.gui.screens.inventory;

import net.minecraft.client.gui.components.inventory.SlotWidget;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/** 26.3's {@code AbstractContainerScreen.hoveredSlot} on 26.4, which keeps the hovered slot's widget instead. */
public final class LegacyHoveredSlot {

    private static volatile Method getter;
    // What an old screen wrote, with the widget 26.4 had hovered then, since 26.4 never reads the old field.
    private static final Map<AbstractContainerScreen<?>, Written> WRITTEN = Collections.synchronizedMap(new WeakHashMap<>());

    private LegacyHoveredSlot() {}

    public static Slot hoveredSlot(AbstractContainerScreen<?> screen) {
        SlotWidget widget = hoveredWidget(screen);
        // 26.3 worked the field out again on each frame, so a written slot lasts while the mouse stays on the same widget.
        Written written = WRITTEN.get(screen);
        if (written != null && written.widget() == widget) return written.slot();
        return widget == null ? null : widget.slot();
    }

    /** {@code screen.hoveredSlot = slot}, as a screen that works out its own hovered slot writes it. */
    public static void setHoveredSlot(AbstractContainerScreen<?> screen, Slot slot) {
        WRITTEN.put(screen, new Written(slot, hoveredWidget(screen)));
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

    private record Written(Slot slot, SlotWidget widget) {}
}
