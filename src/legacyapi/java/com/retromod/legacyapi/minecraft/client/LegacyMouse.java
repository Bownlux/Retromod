/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client;

import java.lang.reflect.Field;

/** {@code MouseHandler.xpos()} and {@code ypos()}, which 26.4 removed while keeping the fields they read. */
public final class LegacyMouse {

    private static volatile Field x;
    private static volatile Field y;

    private LegacyMouse() {}

    public static double xpos(Object handler) {
        Field field = x;
        if (field == null) x = field = field(handler, "xpos");
        return read(field, handler);
    }

    public static double ypos(Object handler) {
        Field field = y;
        if (field == null) y = field = field(handler, "ypos");
        return read(field, handler);
    }

    // A host that renamed the field again answers 0 rather than crashing the mod's input code.
    private static Field field(Object handler, String name) {
        for (Class<?> type = handler.getClass(); type != null; type = type.getSuperclass()) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException notHere) {
                // A subclass of the handler declares nothing; the field sits on MouseHandler itself.
            } catch (RuntimeException inaccessible) {
                return null;
            }
        }
        return null;
    }

    private static double read(Field field, Object handler) {
        if (field == null) return 0;
        try {
            return field.getDouble(handler);
        } catch (IllegalAccessException unreadable) {
            return 0;
        }
    }
}
