/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.gui.screens.inventory;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.components.inventory.SlotGroup;
import net.minecraft.client.gui.components.inventory.SlotWidget;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;

/** 26.3's slot-based container screen calls on 26.4, whose screens hold a widget per slot. */
public final class LegacyContainerSlots {

    private static volatile Method hoveringBox;
    private static volatile Method widgetClicked;
    private static volatile Method quickCrafting;
    private static volatile Method setQuickCrafting;
    private static volatile Method hotbarSwap;
    private static volatile Field slotAction;
    // 26.4 keeps the last clicked slot's widget privately, so an old screen's own double-click slot is kept here.
    private static final Map<AbstractContainerScreen<?>, Slot> LAST_CLICKED = Collections.synchronizedMap(new WeakHashMap<>());

    private LegacyContainerSlots() {}

    /** {@code screen.isHovering(slot, x, y)}: 26.3 tested the slot's 16 by 16 box, which 26.4's box test still does. */
    public static boolean isHovering(AbstractContainerScreen<?> screen, Slot slot, double x, double y) {
        Method method = hoveringBox;
        if (method == null) {
            hoveringBox = method = declared("isHovering", int.class, int.class, int.class, int.class, double.class, double.class);
        }
        return (Boolean) invoke(method, screen, slot.x, slot.y, 16, 16, x, y);
    }

    /** {@code screen.slotClicked(slot, id, button, input)}: the click goes to the slot's widget, or to none for no slot. */
    public static void slotClicked(AbstractContainerScreen<?> screen, Slot slot, int slotId, int button, ContainerInput input) {
        Method method = widgetClicked;
        if (method == null) {
            widgetClicked = method = declared("slotClicked", SlotWidget.class, int.class, int.class, ContainerInput.class);
        }
        // 26.3 sent the slot's own index whenever there was a slot, as 26.4 does for a slot it finds a widget for.
        int id = slot == null ? slotId : slot.index;
        invoke(method, screen, widgetFor(screen, slot), id, button, input);
    }

    /** {@code screen.itemSlotMouseActions}: 26.4 gives each slot widget its own action, so the hovered widget's stands for the list. */
    public static List<Object> itemSlotMouseActions(AbstractContainerScreen<?> screen) {
        SlotWidget widget = widgetFor(screen, LegacyHoveredSlot.hoveredSlot(screen));
        if (widget == null) return List.of();
        Field field = slotAction;
        try {
            if (field == null) {
                field = SlotWidget.class.getDeclaredField("itemSlotMouseAction");
                field.setAccessible(true);
                slotAction = field;
            }
            Object action = field.get(widget);
            return action == null ? List.of() : List.of(action);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Retromod could not read the item action of a slot widget on this Minecraft version", e);
        }
    }

    /** {@code screen.onStopHovering(slot)}: the slot's widget tells its item action the mouse left. */
    public static void onStopHovering(AbstractContainerScreen<?> screen, Slot slot) {
        SlotWidget widget = widgetFor(screen, slot);
        if (widget != null) widget.onStopHovering();
    }

    /** {@code screen.checkHotbarMouseClicked(event)}: 26.4's own swap test, with the keys the mouse button matches. */
    public static void checkHotbarMouseClicked(AbstractContainerScreen<?> screen, MouseButtonEvent event) {
        Method method = hotbarSwap;
        if (method == null) hotbarSwap = method = declared("checkHotbarSwap", Predicate.class);
        Predicate<KeyMapping> pressed = key -> key.matchesMouse(event);
        invoke(method, screen, pressed);
    }

    /** {@code screen.lastClickSlot}: the slot an old screen last recorded for its double-click test. */
    public static Slot lastClickSlot(AbstractContainerScreen<?> screen) {
        return LAST_CLICKED.get(screen);
    }

    public static void setLastClickSlot(AbstractContainerScreen<?> screen, Slot slot) {
        LAST_CLICKED.put(screen, slot);
    }

    /** {@code screen.isQuickCrafting}: 26.4 made the flag private and reads it through a private getter. */
    public static boolean isQuickCrafting(AbstractContainerScreen<?> screen) {
        Method method = quickCrafting;
        if (method == null) quickCrafting = method = declared("isQuickCrafting");
        return (Boolean) invoke(method, screen);
    }

    public static void setQuickCrafting(AbstractContainerScreen<?> screen, boolean value) {
        Method method = setQuickCrafting;
        if (method == null) setQuickCrafting = method = declared("setQuickCrafting", boolean.class);
        invoke(method, screen, value);
    }

    /** The widget 26.4 built for {@code slot}, or null when the screen shows none. */
    public static SlotWidget widgetFor(AbstractContainerScreen<?> screen, Slot slot) {
        if (slot == null) return null;
        Object children = invoke(declaredPublic(screen.getClass(), "children"), screen);
        for (Object child : (List<?>) children) {
            if (child instanceof SlotWidget widget && widget.slot() == slot) return widget;
            // The screen adds its slot widgets in groups, one group per section of the menu.
            if (child instanceof SlotGroup group) {
                for (SlotWidget widget : group.children()) {
                    if (widget.slot() == slot) return widget;
                }
            }
        }
        return null;
    }

    // These are protected or private on the host, and an old mod calls them from its own screen through Retromod's copy of this class.
    private static Method declared(String name, Class<?>... types) {
        try {
            Method method = AbstractContainerScreen.class.getDeclaredMethod(name, types);
            method.setAccessible(true);
            return method;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Retromod could not find AbstractContainerScreen." + name
                    + " in the shape it expects on this Minecraft version", e);
        }
    }

    private static Method declaredPublic(Class<?> type, String name) {
        try {
            return type.getMethod(name);
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException("Retromod could not list the widgets of " + type.getName(), e);
        }
    }

    private static Object invoke(Method method, Object target, Object... args) {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException failed) {
            Throwable cause = failed.getCause();
            if (cause instanceof RuntimeException runtime) throw runtime;
            if (cause instanceof Error error) throw error;
            throw new IllegalStateException(cause);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Retromod could not call " + method.getName() + " on a container screen", e);
        }
    }
}
